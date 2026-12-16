use crate::{Operation, Result, Status, abi::*, codec};
use rayon::prelude::*;
use std::sync::OnceLock;

type Add = fn(&[u8], &mut [u8], i32);
const CHUNK: usize = 4096;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(i32)]
pub enum Backend {
    Scalar = BACKEND_SCALAR as i32,
    Sse2 = BACKEND_SSE2 as i32,
    Avx2 = BACKEND_AVX2 as i32,
    Avx512 = BACKEND_AVX512 as i32,
    Neon = BACKEND_NEON as i32,
}

fn selected() -> (Backend, Add) {
    static BACKEND: OnceLock<(Backend, Add)> = OnceLock::new();
    *BACKEND.get_or_init(|| {
        #[cfg(all(target_arch = "x86_64", target_endian = "little"))]
        {
            if std::is_x86_feature_detected!("avx512f") {
                return (Backend::Avx512, x86::add512);
            }
            if std::is_x86_feature_detected!("avx2") {
                return (Backend::Avx2, x86::add256);
            }
            if std::is_x86_feature_detected!("sse2") {
                return (Backend::Sse2, x86::add128);
            }
        }
        #[cfg(all(target_arch = "aarch64", target_endian = "little"))]
        if std::arch::is_aarch64_feature_detected!("neon") {
            return (Backend::Neon, neon);
        }
        (Backend::Scalar, add_scalar)
    })
}

pub fn backend() -> Backend {
    selected().0
}

pub fn add_scalar(input: &[u8], output: &mut [u8], addend: i32) {
    for (value, result) in input
        .as_chunks::<4>()
        .0
        .iter()
        .zip(output.as_chunks_mut::<4>().0)
    {
        *result = i32::from_le_bytes(*value)
            .wrapping_add(addend)
            .to_le_bytes();
    }
}

#[cfg(all(target_arch = "x86_64", target_endian = "little"))]
mod x86 {
    use super::add_scalar;
    use std::arch::x86_64::*;

    macro_rules! kernel {
        ($public:ident, $inner:ident, $size:literal, $feature:literal, $vector:ty, $broadcast:ident, $load:ident, $add:ident, $store:ident) => {
            pub(super) fn $public(input: &[u8], output: &mut [u8], addend: i32) {
                // SAFETY: selected() dispatches only when the CPU supports this kernel.
                unsafe { $inner(input, output, addend) }
            }

            #[target_feature(enable = $feature)]
            unsafe fn $inner(input: &[u8], output: &mut [u8], addend: i32) {
                let elements = input.len().min(output.len());
                let bulk = elements / $size * $size;
                let addend_vector = $broadcast(addend);
                for offset in (0..bulk).step_by($size) {
                    // SAFETY: each full vector lies within both slices. The intrinsics allow unaligned addresses.
                    unsafe {
                        let value = $load(input.as_ptr().add(offset).cast::<$vector>());
                        $store(
                            output.as_mut_ptr().add(offset).cast::<$vector>(),
                            $add(value, addend_vector),
                        );
                    }
                }
                add_scalar(&input[bulk..], &mut output[bulk..], addend);
            }
        };
    }
    kernel!(
        add128,
        sse2,
        16,
        "sse2",
        __m128i,
        _mm_set1_epi32,
        _mm_loadu_si128,
        _mm_add_epi32,
        _mm_storeu_si128
    );
    kernel!(
        add256,
        avx2,
        32,
        "avx2",
        __m256i,
        _mm256_set1_epi32,
        _mm256_loadu_si256,
        _mm256_add_epi32,
        _mm256_storeu_si256
    );
    kernel!(
        add512,
        avx512,
        64,
        "avx512f",
        __m512i,
        _mm512_set1_epi32,
        _mm512_loadu_si512,
        _mm512_add_epi32,
        _mm512_storeu_si512
    );

    pub(super) fn compare256(expected: &[u8], observed: &[u8]) -> (u32, u32) {
        // SAFETY: the dispatcher checks AVX2 and dense matching guarantees equal-sized rows.
        unsafe { compare_avx2(expected, observed) }
    }

    #[target_feature(enable = "avx2")]
    unsafe fn compare_avx2(expected: &[u8], observed: &[u8]) -> (u32, u32) {
        let bulk = expected.len().min(observed.len()) / 32 * 32;
        let mut count = 0;
        let mut first = u32::MAX;
        for offset in (0..bulk).step_by(32) {
            // SAFETY: equal input lengths and the bulk bound cover both unaligned vector loads.
            let (expected, observed) = unsafe {
                (
                    _mm256_loadu_si256(expected.as_ptr().add(offset).cast()),
                    _mm256_loadu_si256(observed.as_ptr().add(offset).cast()),
                )
            };
            let matches =
                _mm256_movemask_ps(_mm256_castsi256_ps(_mm256_cmpeq_epi32(expected, observed)));
            let different = !(matches as u8);
            if different != 0 {
                count += different.count_ones();
                first = first.min((offset / 4) as u32 + different.trailing_zeros());
            }
        }
        let (tail_count, tail_first) = super::compare_scalar(&expected[bulk..], &observed[bulk..]);
        (
            count + tail_count,
            first.min(tail_first.saturating_add((bulk / 4) as u32)),
        )
    }
}

pub(crate) fn compare_i32(expected: &[u8], observed: &[u8]) -> (u32, u32) {
    type Compare = fn(&[u8], &[u8]) -> (u32, u32);
    static COMPARE: OnceLock<Compare> = OnceLock::new();
    let compare = COMPARE.get_or_init(|| {
        #[cfg(all(target_arch = "x86_64", target_endian = "little"))]
        if std::is_x86_feature_detected!("avx2") {
            return x86::compare256;
        }
        compare_scalar
    });
    // AVX2 reads equal-sized slices. Check before dispatch even for internal Rust callers.
    assert_eq!(expected.len(), observed.len());
    compare(expected, observed)
}

fn compare_scalar(expected: &[u8], observed: &[u8]) -> (u32, u32) {
    let mut count = 0;
    let mut first = u32::MAX;
    for (index, (expected, observed)) in expected
        .as_chunks::<4>()
        .0
        .iter()
        .zip(observed.as_chunks::<4>().0)
        .enumerate()
    {
        if expected != observed {
            count += 1;
            first = first.min(index as u32);
        }
    }
    (count, first)
}

#[cfg(all(target_arch = "aarch64", target_endian = "little"))]
fn neon(input: &[u8], output: &mut [u8], addend: i32) {
    use std::arch::aarch64::*;

    #[target_feature(enable = "neon")]
    unsafe fn run(input: &[u8], output: &mut [u8], addend: i32) {
        let bulk = input.len().min(output.len()) / 16 * 16;
        let scalar = vdupq_n_s32(addend);
        for offset in (0..bulk).step_by(16) {
            // SAFETY: full 16-byte loads/stores remain inside the slices and NEON accepts unaligned addresses.
            unsafe {
                let value = vreinterpretq_s32_u8(vld1q_u8(input.as_ptr().add(offset)));
                vst1q_u8(
                    output.as_mut_ptr().add(offset),
                    vreinterpretq_u8_s32(vaddq_s32(value, scalar)),
                );
            }
        }
        add_scalar(&input[bulk..], &mut output[bulk..], addend);
    }

    // SAFETY: selected() checks the feature before dispatching.
    unsafe { run(input, output, addend) }
}

impl Operation {
    pub fn output_bytes(self, input_len: usize) -> Result<usize> {
        let (input, output) = self.strides();
        if !input_len.is_multiple_of(input) {
            return Err(Status::INVALID_ARGUMENT);
        }
        if self == Self::Hash64 {
            return Ok(8);
        }
        if self == Self::CompressLz4 {
            return codec::lz4_output_bytes(input_len);
        }
        (input_len / input)
            .checked_mul(output)
            .ok_or(Status::INVALID_ARGUMENT)
    }
}

pub fn split_io(
    data: &mut [u8],
    input: std::ops::Range<usize>,
    output: std::ops::Range<usize>,
) -> Result<(&[u8], &mut [u8])> {
    if input.start > input.end
        || output.start > output.end
        || input.end > data.len()
        || output.end > data.len()
    {
        return Err(Status::INVALID_ARGUMENT);
    }
    if input.is_empty() {
        return Ok((&[], &mut data[output]));
    }
    if output.is_empty() {
        return Ok((&data[input], &mut []));
    }
    if input.end <= output.start {
        let (before, after) = data.split_at_mut(output.start);
        Ok((&before[input], &mut after[..output.len()]))
    } else if output.end <= input.start {
        let (before, after) = data.split_at_mut(input.start);
        Ok((&after[..input.len()], &mut before[output]))
    } else {
        Err(Status::INVALID_ARGUMENT)
    }
}

pub fn execute(op: Operation, input: &[u8], output: &mut [u8], parameter: i32) -> Result<()> {
    execute_controlled(op, input, output, parameter, None, || Ok(()))
}

pub fn execute_controlled(
    op: Operation,
    input: &[u8],
    output: &mut [u8],
    parameter: i32,
    pool: Option<&rayon::ThreadPool>,
    check: impl Fn() -> Result<()> + Sync,
) -> Result<()> {
    if let Some(pool) =
        pool.filter(|pool| can_parallelize(op, input.len(), pool.current_num_threads()))
    {
        return pool.install(|| execute_rows(op, input, output, parameter, true, &check));
    }
    execute_rows(op, input, output, parameter, false, check)
}

pub(crate) fn execute_on_worker(
    op: Operation,
    input: &[u8],
    output: &mut [u8],
    parameter: i32,
    check: impl Fn() -> Result<()> + Sync,
) -> Result<()> {
    let parallel = can_parallelize(op, input.len(), rayon::current_num_threads());
    execute_rows(op, input, output, parameter, parallel, check)
}

fn can_parallelize(op: Operation, bytes: usize, threads: usize) -> bool {
    threads > 1
        && !matches!(op, Operation::Hash64 | Operation::CompressLz4)
        && bytes / op.strides().0 >= CHUNK * 4
}

fn execute_rows(
    op: Operation,
    input: &[u8],
    output: &mut [u8],
    parameter: i32,
    parallel: bool,
    check: impl Fn() -> Result<()> + Sync,
) -> Result<()> {
    let size = op.output_bytes(input.len())?;
    let output = output.get_mut(..size).ok_or(Status::BUFFER_TOO_SMALL)?;
    check()?;
    if op == Operation::CompressLz4 {
        return codec::compress_lz4_buffer(input, output);
    }
    if op == Operation::Hash64 {
        let mut hash = 0xcbf29ce484222325_u64;
        for chunk in input.chunks(CHUNK) {
            check()?;
            for &byte in chunk {
                hash = (hash ^ u64::from(byte)).wrapping_mul(0x100000001b3);
            }
        }
        output.copy_from_slice(&hash.to_le_bytes());
        return Ok(());
    }
    let (input_stride, output_stride) = op.strides();
    let run = |input, output| {
        check()?;
        rows(op, input, output, parameter);
        Ok(())
    };
    if parallel {
        input
            .par_chunks(CHUNK * input_stride)
            .zip(output.par_chunks_mut(CHUNK * output_stride))
            .try_for_each(|(inp, out)| run(inp, out))?;
    } else {
        for (inp, out) in input
            .chunks(CHUNK * input_stride)
            .zip(output.chunks_mut(CHUNK * output_stride))
        {
            run(inp, out)?;
        }
    }
    Ok(())
}

fn rows(op: Operation, input: &[u8], output: &mut [u8], parameter: i32) {
    if op == Operation::AddI32 {
        selected().1(input, output, parameter);
        return;
    }
    let (inp, out) = op.strides();
    for (row, result) in input.chunks_exact(inp).zip(output.chunks_exact_mut(out)) {
        let number = |i: usize| f32::from_le_bytes(row[4 * i..4 * i + 4].try_into().unwrap());
        match op {
            Operation::TransformPoints => {
                let x = number(0);
                let y = number(1);
                result[..4]
                    .copy_from_slice(&(x * number(2) + y * number(3) + number(6)).to_le_bytes());
                result[4..]
                    .copy_from_slice(&(x * number(4) + y * number(5) + number(7)).to_le_bytes());
            }
            Operation::HitTest => {
                let x = number(0);
                let y = number(1);
                let inside = x >= number(2) && x < number(4) && y >= number(3) && y < number(5);
                result.copy_from_slice(&i32::from(inside).to_le_bytes());
            }
            Operation::Lerp => result
                .copy_from_slice(&(number(0) + (number(1) - number(0)) * number(2)).to_le_bytes()),
            Operation::MatchPairs => {
                result.copy_from_slice(&i32::from(row[..4] == row[4..]).to_le_bytes())
            }
            Operation::CircleSdf => {
                result.copy_from_slice(&(number(0).hypot(number(1)) - number(2)).to_le_bytes())
            }
            Operation::TransformMat4 => {
                for (index, scalar) in result.as_chunks_mut::<4>().0.iter_mut().enumerate() {
                    let base = 4 + 4 * index;
                    let value = number(0) * number(base)
                        + number(1) * number(base + 1)
                        + number(2) * number(base + 2)
                        + number(3) * number(base + 3);
                    *scalar = value.to_le_bytes();
                }
            }
            Operation::AddI32 | Operation::Hash64 | Operation::CompressLz4 => unreachable!(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detected_simd_matches_scalar_unaligned_with_tail_and_wrapping() {
        for count in [0, 1, 3, 4, 7, 8, 15, 16, 17, 1_024, 16_385, 65_536] {
            let size = count * 4;
            let mut input = vec![0; size + 1];
            for (index, row) in input[1..].as_chunks_mut::<4>().0.iter_mut().enumerate() {
                *row = i32::MAX.wrapping_sub(index as i32).to_le_bytes();
            }
            let mut scalar = vec![0; size];
            let mut simd = vec![0; size + 1];
            add_scalar(&input[1..], &mut scalar, 42);
            execute(Operation::AddI32, &input[1..], &mut simd[1..], 42).unwrap();
            assert_eq!(scalar, simd[1..]);
        }
    }
}
