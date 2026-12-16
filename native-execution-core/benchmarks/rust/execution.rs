use criterion::{BenchmarkId, Criterion, Throughput, criterion_group, criterion_main};
use rnec_core::{Operation, codec, compute, structure::Structure};
use std::hint::black_box;

fn execution(c: &mut Criterion) {
    let mut group = c.benchmark_group("add_i32");
    for size in [1, 16, 256, 1_024, 16_384, 65_536, 1_000_000] {
        let input = vec![7; size * 4];
        let mut output = vec![0; size * 4];
        group.throughput(Throughput::Elements(size as u64));
        group.bench_with_input(BenchmarkId::new("scalar", size), &input, |b, input| {
            b.iter(|| compute::add_scalar(black_box(input), black_box(&mut output), black_box(19)));
        });
        group.bench_with_input(
            BenchmarkId::new(format!("{:?}", compute::backend()), size),
            &input,
            |b, input| {
                b.iter(|| {
                    compute::execute(
                        Operation::AddI32,
                        black_box(input),
                        black_box(&mut output),
                        black_box(19),
                    )
                    .unwrap()
                });
            },
        );
    }
    group.finish();
    let input = vec![0; 1_000_000 * 4];
    let mut output = vec![0; input.len()];
    let pool = rayon::ThreadPoolBuilder::new()
        .num_threads(4)
        .build()
        .unwrap();
    c.bench_function("add_i32_parallel_1m", |b| {
        b.iter(|| {
            compute::execute_controlled(
                Operation::AddI32,
                black_box(&input),
                black_box(&mut output),
                1,
                Some(&pool),
                || Ok(()),
            )
            .unwrap()
        });
    });
    let pattern =
        Structure::from_json(format!("{{\"blocks\":[{}0]}}", "0,".repeat(999_999)).as_bytes())
            .unwrap();
    let mut result = [0; 16];
    c.bench_function("structure_parallel_1m", |b| {
        b.iter(|| {
            pattern
                .match_snapshot(black_box(&input), black_box(&mut result), Some(&pool))
                .unwrap()
        });
    });
    c.bench_function("lz4_4mb", |b| {
        b.iter(|| black_box(codec::compress_lz4(black_box(&input))))
    });
}

criterion_group!(benches, execution);
criterion_main!(benches);
