use crate::{Result, Status, abi::*, compute};
use rayon::prelude::*;

const MAGIC: &[u8; 4] = b"RNST";
const VERSION: u32 = 1;
const HEADER: usize = 16;
const MAX_SLOTS: usize = 16_777_216;

#[derive(Debug)]
pub struct Structure {
    slots: usize,
    blocks: Blocks,
}

#[derive(Debug)]
enum Blocks {
    Dense(Vec<u8>),
    Sparse(Vec<(usize, i32)>),
}

impl Structure {
    pub fn from_json(bytes: &[u8]) -> Result<Self> {
        let document: serde_json::Value =
            serde_json::from_slice(bytes).map_err(|_| Status::INVALID_ARGUMENT)?;
        let blocks = document
            .get("blocks")
            .and_then(serde_json::Value::as_array)
            .ok_or(Status::INVALID_ARGUMENT)?;
        if blocks.len() > MAX_SLOTS {
            return Err(Status::INVALID_ARGUMENT);
        }
        let decode = |value: &serde_json::Value| {
            value
                .as_i64()
                .and_then(|id| i32::try_from(id).ok())
                .ok_or(Status::INVALID_ARGUMENT)
        };
        let slots = blocks.len();
        if blocks.iter().all(|value| !value.is_null()) {
            let mut dense = Vec::new();
            dense
                .try_reserve_exact(slots * 4)
                .map_err(|_| Status::ALLOCATION)?;
            for value in blocks {
                dense.extend_from_slice(&decode(value)?.to_le_bytes());
            }
            return Ok(Self {
                slots,
                blocks: Blocks::Dense(dense),
            });
        }
        let entries = blocks
            .iter()
            .enumerate()
            .filter(|(_, value)| !value.is_null())
            .map(|(index, value)| Ok((index, decode(value)?)))
            .collect::<Result<_>>()?;
        Ok(Self {
            slots,
            blocks: Blocks::Sparse(entries),
        })
    }

    pub fn from_binary(bytes: &[u8]) -> Result<Self> {
        let word = |row: &[u8]| u32::from_le_bytes(row.try_into().unwrap());
        if bytes.len() < HEADER || &bytes[..4] != MAGIC || word(&bytes[4..8]) != VERSION {
            return Err(Status::INVALID_ARGUMENT);
        }
        let slots = word(&bytes[8..12]) as usize;
        let count = word(&bytes[12..16]) as usize;
        if slots > MAX_SLOTS || count > slots || bytes.len() != HEADER + count * 8 {
            return Err(Status::INVALID_ARGUMENT);
        }
        let rows = bytes[HEADER..].as_chunks::<8>().0;
        if slots == count {
            let mut dense = Vec::new();
            dense
                .try_reserve_exact(slots * 4)
                .map_err(|_| Status::ALLOCATION)?;
            for (index, row) in rows.iter().enumerate() {
                if word(&row[..4]) as usize != index {
                    return Err(Status::INVALID_ARGUMENT);
                }
                dense.extend_from_slice(&row[4..]);
            }
            return Ok(Self {
                slots,
                blocks: Blocks::Dense(dense),
            });
        }
        let mut entries = Vec::new();
        entries
            .try_reserve_exact(count)
            .map_err(|_| Status::ALLOCATION)?;
        for row in rows {
            let index = word(&row[..4]) as usize;
            if index >= slots
                || entries
                    .last()
                    .is_some_and(|&(previous, _)| previous >= index)
            {
                return Err(Status::INVALID_ARGUMENT);
            }
            entries.push((index, word(&row[4..]) as i32));
        }
        Ok(Self {
            slots,
            blocks: Blocks::Sparse(entries),
        })
    }

    pub fn binary_bytes(&self) -> usize {
        HEADER + self.count() * 8
    }

    pub fn storage_bytes(&self) -> usize {
        match &self.blocks {
            Blocks::Dense(bytes) => bytes.capacity(),
            Blocks::Sparse(entries) => entries.capacity() * std::mem::size_of::<(usize, i32)>(),
        }
    }

    fn count(&self) -> usize {
        match &self.blocks {
            Blocks::Dense(_) => self.slots,
            Blocks::Sparse(entries) => entries.len(),
        }
    }

    pub fn encode(&self, output: &mut [u8]) -> Result<usize> {
        let length = self.binary_bytes();
        let out = output.get_mut(..length).ok_or(Status::BUFFER_TOO_SMALL)?;
        out[..4].copy_from_slice(MAGIC);
        out[4..8].copy_from_slice(&VERSION.to_le_bytes());
        out[8..12].copy_from_slice(&(self.slots as u32).to_le_bytes());
        out[12..16].copy_from_slice(&(self.count() as u32).to_le_bytes());
        let rows = out[HEADER..].as_chunks_mut::<8>().0;
        match &self.blocks {
            Blocks::Dense(bytes) => {
                for (index, (id, row)) in bytes.as_chunks::<4>().0.iter().zip(rows).enumerate() {
                    row[..4].copy_from_slice(&(index as u32).to_le_bytes());
                    row[4..].copy_from_slice(id);
                }
            }
            Blocks::Sparse(entries) => {
                for (&(index, id), row) in entries.iter().zip(rows) {
                    row[..4].copy_from_slice(&(index as u32).to_le_bytes());
                    row[4..].copy_from_slice(&id.to_le_bytes());
                }
            }
        }
        Ok(length)
    }

    pub fn match_snapshot(
        &self,
        snapshot: &[u8],
        result: &mut [u8],
        pool: Option<&rayon::ThreadPool>,
    ) -> Result<()> {
        if snapshot.len() != self.slots * 4 {
            return Err(Status::INVALID_ARGUMENT);
        }
        let out = result
            .get_mut(..STRUCTURE_RESULT_BYTES as usize)
            .ok_or(Status::BUFFER_TOO_SMALL)?;
        let scan_sparse = |rows: &[(usize, i32)]| {
            let mut mismatches = 0_u32;
            let mut first = u32::MAX;
            for &(index, id) in rows {
                if snapshot[index * 4..index * 4 + 4] != id.to_le_bytes() {
                    mismatches += 1;
                    first = first.min(index as u32);
                }
            }
            (mismatches, first)
        };
        let pool = pool.filter(|pool| pool.current_num_threads() > 1 && self.count() >= 16_384);
        let combine = |a: (u32, u32), b: (u32, u32)| (a.0 + b.0, a.1.min(b.1));
        const ROWS: usize = 4096;
        let (mismatches, first) = match (&self.blocks, pool) {
            (Blocks::Dense(expected), Some(pool)) => pool.install(|| {
                expected
                    .par_chunks(ROWS * 4)
                    .zip(snapshot.par_chunks(ROWS * 4))
                    .enumerate()
                    .map(|(chunk, (expected, observed))| {
                        let (count, first) = compute::compare_i32(expected, observed);
                        (count, first.saturating_add((chunk * ROWS) as u32))
                    })
                    .reduce(|| (0, u32::MAX), combine)
            }),
            (Blocks::Dense(expected), None) => compute::compare_i32(expected, snapshot),
            (Blocks::Sparse(entries), Some(pool)) => pool.install(|| {
                entries
                    .par_chunks(ROWS)
                    .map(scan_sparse)
                    .reduce(|| (0, u32::MAX), combine)
            }),
            (Blocks::Sparse(entries), None) => scan_sparse(entries),
        };
        let mut put = |offset: u32, value: u32| {
            let offset = offset as usize;
            out[offset..offset + 4].copy_from_slice(&value.to_le_bytes());
        };
        put(STRUCTURE_MATCHES_OFFSET, self.count() as u32 - mismatches);
        put(STRUCTURE_MISMATCHES_OFFSET, mismatches);
        put(STRUCTURE_FIRST_MISMATCH_OFFSET, first);
        put(STRUCTURE_SLOTS_OFFSET, self.slots as u32);
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn compile_round_trip_and_match() {
        let pattern = Structure::from_json(br#"{"blocks":[1,null,-17]}"#).unwrap();
        let mut binary = vec![0; pattern.binary_bytes()];
        pattern.encode(&mut binary).unwrap();
        let restored = Structure::from_binary(&binary).unwrap();
        let source: Vec<u8> = [1_i32, 5, 6]
            .into_iter()
            .flat_map(i32::to_le_bytes)
            .collect();
        let mut result = [0; STRUCTURE_RESULT_BYTES as usize];
        restored.match_snapshot(&source, &mut result, None).unwrap();
        assert_eq!(result, [1, 0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 3, 0, 0, 0]);
        binary[24] = 0;
        assert!(Structure::from_binary(&binary).is_err());
    }

    #[test]
    fn dense_simd_and_parallel_matching_preserve_counts_and_first_index() {
        const SLOTS: usize = 16_401;
        let json = format!("{{\"blocks\":[{}3]}}", "3,".repeat(SLOTS - 1));
        let pattern = Structure::from_json(json.as_bytes()).unwrap();
        assert_eq!(pattern.storage_bytes(), SLOTS * 4);
        let mut binary = vec![0; pattern.binary_bytes()];
        pattern.encode(&mut binary).unwrap();
        let restored = Structure::from_binary(&binary).unwrap();
        let mut snapshot: Vec<_> = (0..SLOTS).flat_map(|_| 3_i32.to_le_bytes()).collect();
        for wrong in [4_097, 16_400] {
            snapshot[wrong * 4] = 7;
        }
        let pool = rayon::ThreadPoolBuilder::new()
            .num_threads(2)
            .build()
            .unwrap();
        let mut result = [0; STRUCTURE_RESULT_BYTES as usize];
        let mut parallel = result;
        restored
            .match_snapshot(&snapshot, &mut result, None)
            .unwrap();
        restored
            .match_snapshot(&snapshot, &mut parallel, Some(&pool))
            .unwrap();
        assert_eq!(result, parallel);
        assert_eq!(result[4..8], 2_u32.to_le_bytes());
        assert_eq!(result[8..12], 4_097_u32.to_le_bytes());
    }
}
