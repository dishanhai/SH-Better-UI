use crate::{Result, Status, abi::*};
use std::collections::HashMap;

pub fn zigzag_encode(value: i64) -> u64 {
    ((value << 1) ^ (value >> 63)) as u64
}

pub fn zigzag_decode(value: u64) -> i64 {
    ((value >> 1) as i64) ^ -((value & 1) as i64)
}

pub fn write_varint(mut value: u64, out: &mut Vec<u8>) {
    while value >= 128 {
        out.push((value as u8 & 127) | 128);
        value >>= 7;
    }
    out.push(value as u8);
}

pub fn read_varint(input: &mut &[u8]) -> Result<u64> {
    let mut remaining = *input;
    let mut value = 0;
    for shift in (0..64).step_by(7) {
        let (&byte, rest) = remaining.split_first().ok_or(Status::INVALID_ARGUMENT)?;
        remaining = rest;
        if shift == 63 && byte > 1 {
            return Err(Status::INVALID_ARGUMENT);
        }
        value |= u64::from(byte & 127) << shift;
        if byte < 128 {
            if shift != 0 && byte == 0 {
                return Err(Status::INVALID_ARGUMENT);
            }
            *input = remaining;
            return Ok(value);
        }
    }
    Err(Status::INVALID_ARGUMENT)
}

pub fn encode_delta(values: &[i64], output: &mut Vec<u8>) {
    let mut prev = 0;
    for &value in values {
        write_varint(zigzag_encode(value.wrapping_sub(prev)), output);
        prev = value;
    }
}

pub fn decode_delta(mut bytes: &[u8], output: &mut [i64]) -> Result<()> {
    let mut prev = 0_i64;
    for value in output {
        prev = prev.wrapping_add(zigzag_decode(read_varint(&mut bytes)?));
        *value = prev;
    }
    if !bytes.is_empty() {
        return Err(Status::INVALID_ARGUMENT);
    }
    Ok(())
}

pub fn pack(values: &[u32], bits: u32) -> Result<Vec<u8>> {
    let mut packed = Vec::new();
    let limit = 1_u64
        .checked_shl(bits)
        .filter(|_| (1..=32).contains(&bits))
        .ok_or(Status::INVALID_ARGUMENT)?;
    let mut accumulator = 0_u64;
    let mut filled = 0;
    for &value in values {
        if u64::from(value) >= limit {
            return Err(Status::INVALID_ARGUMENT);
        }
        accumulator |= u64::from(value) << filled;
        filled += bits;
        while filled >= 8 {
            packed.push(accumulator as u8);
            accumulator >>= 8;
            filled -= 8;
        }
    }
    if filled != 0 {
        packed.push(accumulator as u8);
    }
    Ok(packed)
}

pub fn packed_at(bytes: &[u8], bits: u32, index: usize) -> Result<u32> {
    if !(1..=32).contains(&bits) {
        return Err(Status::INVALID_ARGUMENT);
    }
    let bit = index
        .checked_mul(bits as usize)
        .ok_or(Status::INVALID_ARGUMENT)?;
    let byte = bit / 8;
    let shift = bit % 8;
    let length = (shift + bits as usize).div_ceil(8);
    let end = byte.checked_add(length).ok_or(Status::INVALID_ARGUMENT)?;
    let mut word = [0_u8; 8];
    word[..length].copy_from_slice(bytes.get(byte..end).ok_or(Status::INVALID_ARGUMENT)?);
    Ok(((u64::from_le_bytes(word) >> shift) & ((1_u64 << bits) - 1)) as u32)
}

pub fn intern<T: Copy + Eq + std::hash::Hash>(values: &[T]) -> Result<(Vec<T>, Vec<u32>)> {
    let mut unique = Vec::new();
    let mut ids = Vec::with_capacity(values.len());
    let mut index = HashMap::new();
    for &value in values {
        let next = u32::try_from(unique.len()).map_err(|_| Status::INVALID_ARGUMENT)?;
        let id = *index.entry(value).or_insert_with(|| {
            unique.push(value);
            next
        });
        ids.push(id);
    }
    Ok((unique, ids))
}

pub fn compress_lz4(input: &[u8]) -> Vec<u8> {
    lz4_flex::block::compress(input)
}

pub fn decompress_lz4(input: &[u8], output: &mut [u8]) -> Result<usize> {
    lz4_flex::block::decompress_into(input, output).map_err(|error| match error {
        lz4_flex::block::DecompressError::OutputTooSmall { .. } => Status::BUFFER_TOO_SMALL,
        _ => Status::INVALID_ARGUMENT,
    })
}

pub fn lz4_output_bytes(length: usize) -> Result<usize> {
    let bytes = length as u128 * u128::from(LZ4_WORST_PER_100) / 100
        + u128::from(LZ4_WORST_OVERHEAD + LZ4_HEADER_BYTES);
    usize::try_from(bytes)
        .ok()
        .filter(|&size| size <= i32::MAX as usize)
        .ok_or(Status::INVALID_ARGUMENT)
}

pub fn compress_lz4_buffer(input: &[u8], output: &mut [u8]) -> Result<()> {
    if output.len() < lz4_output_bytes(input.len())? {
        return Err(Status::BUFFER_TOO_SMALL);
    }
    let (header, payload) = output.split_at_mut(LZ4_HEADER_BYTES as usize);
    let length =
        lz4_flex::block::compress_into(input, payload).map_err(|_| Status::BUFFER_TOO_SMALL)?;
    header.copy_from_slice(&(length as u32).to_le_bytes());
    Ok(())
}

pub fn decompress_lz4_buffer(input: &[u8], output: &mut [u8]) -> Result<usize> {
    let (header, payload) = input
        .split_at_checked(LZ4_HEADER_BYTES as usize)
        .ok_or(Status::INVALID_ARGUMENT)?;
    let length = u32::from_le_bytes(header.try_into().unwrap()) as usize;
    decompress_lz4(
        payload.get(..length).ok_or(Status::INVALID_ARGUMENT)?,
        output,
    )
}

/// # Safety
/// The file must remain immutable and untruncated while this mapping or borrowed data is live.
pub unsafe fn map_read_only(file: &std::fs::File) -> std::io::Result<memmap2::Mmap> {
    // SAFETY: the caller guarantees the backing file cannot change while mapped.
    unsafe { memmap2::MmapOptions::new().map(file) }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_edge_values_and_reject_overflow() {
        let values = [0, i64::MIN, i64::MAX, -17, 17, 0];
        let mut payload = Vec::new();
        encode_delta(&values, &mut payload);
        let mut restored = [0; 6];
        decode_delta(&payload, &mut restored).unwrap();
        assert_eq!(restored, values);
        assert_eq!(
            read_varint(&mut &[255; 20][..]),
            Err(Status::INVALID_ARGUMENT)
        );
        assert_eq!(
            read_varint(&mut &[128, 0][..]),
            Err(Status::INVALID_ARGUMENT)
        );
        let compressed = compress_lz4(&payload);
        let mut uncompressed = vec![0; payload.len()];
        assert_eq!(
            decompress_lz4(&compressed, &mut uncompressed),
            Ok(payload.len())
        );
        assert_eq!(uncompressed, payload);
    }

    #[test]
    fn palette_and_random_access_pack() {
        let (palette, keys) = intern(&["a", "c", "a", "b"]).unwrap();
        assert_eq!(palette, ["a", "c", "b"]);
        let keys_bytes = pack(&keys, 7).unwrap();
        for (position, &key) in keys.iter().enumerate() {
            assert_eq!(packed_at(&keys_bytes, 7, position), Ok(key));
        }
        assert_eq!(packed_at(&keys_bytes, 7, 4), Err(Status::INVALID_ARGUMENT));
        for bits in 1..=32 {
            let keys: Vec<_> = (0_u32..128)
                .map(|value| value.wrapping_mul(0x9e3779b9) >> (32 - bits))
                .collect();
            let payload = pack(&keys, bits).unwrap();
            for (index, value) in keys.into_iter().enumerate() {
                assert_eq!(packed_at(&payload, bits, index), Ok(value));
            }
        }
    }
}
