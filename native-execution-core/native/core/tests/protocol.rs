use rnec_core::{
    Operation, Status,
    abi::*,
    command,
    scheduler::{Options, Scheduler},
    structure::Structure,
};
use std::{
    thread,
    time::{Duration, Instant},
};

fn put(bytes: &mut [u8], offset: usize, value: u32) {
    bytes[offset..offset + 4].copy_from_slice(&value.to_le_bytes());
}

fn program() -> Vec<u8> {
    let mut bytes = vec![0; COMMAND_HEADER_BYTES as usize + COMMAND_BYTES as usize];
    put(&mut bytes, 0, COMMAND_MAGIC);
    put(&mut bytes, 4, PROTOCOL_VERSION);
    put(&mut bytes, 8, 1);
    let row = &mut bytes[COMMAND_HEADER_BYTES as usize..];
    put(
        row,
        COMMAND_OPERATION_OFFSET as usize,
        Operation::AddI32 as u32,
    );
    put(row, COMMAND_INPUT_LENGTH_OFFSET as usize, 4);
    put(row, COMMAND_OUTPUT_OFFSET as usize, 4);
    put(row, COMMAND_OUTPUT_LENGTH_OFFSET as usize, 4);
    put(row, COMMAND_PARAMETER_OFFSET as usize, 2);
    put(row, COMMAND_DEPENDENCY_OFFSET as usize, u32::MAX);
    bytes
}

#[test]
fn mutated_and_truncated_protocols_are_checked_before_writing() {
    let valid = program();
    let mut bytes = [0_u8; 8];
    command::execute(&valid, &mut bytes, None).unwrap();
    assert_eq!(bytes[4], 2);
    for length in 0..valid.len() {
        let mut scratch = [0; 8];
        assert!(command::execute(&valid[..length], &mut scratch, None).is_err());
        assert_eq!(scratch, [0; 8]);
    }
    for index in 0..valid.len() {
        for value in 0..=u8::MAX {
            let mut mutated = valid.clone();
            mutated[index] = value;
            let mut scratch = [0; 8];
            if command::execute(&mutated, &mut scratch, None).is_err() {
                assert_eq!(scratch, [0; 8]);
            }
        }
    }
    let mut seed = 0x52c104ac_u32;
    for length in 0..1024 {
        let garbage: Vec<_> = (0..length)
            .map(|_| {
                seed ^= seed << 13;
                seed ^= seed >> 17;
                seed ^= seed << 5;
                seed as u8
            })
            .collect();
        let _ = Structure::from_binary(&garbage);
        let _ = command::execute(&garbage, &mut bytes, None);
    }
}

#[test]
fn scheduler_handles_cancellation_failed_dependencies_and_cross_context() {
    let pool = Scheduler::new(1, 3, 16 * 1024 * 1024, None).unwrap();
    let (unblock, blocked) = std::sync::mpsc::channel();
    let (entered, worker) = std::sync::mpsc::channel();
    pool.pool().spawn(move || {
        let _ = entered.send(());
        let _ = blocked.recv_timeout(Duration::from_secs(10));
    });
    worker.recv_timeout(Duration::from_secs(5)).unwrap();
    let input = vec![0; 8192];
    let cancelled = pool
        .submit(Operation::Hash64, &input, Options::default())
        .unwrap();
    let next = pool
        .submit(
            Operation::AddI32,
            &[0; 4],
            Options {
                dependency: Some(cancelled.clone()),
                ..Options::default()
            },
        )
        .unwrap();
    let expired = pool
        .submit(
            Operation::AddI32,
            &[0; 4],
            Options {
                timeout: Some(Duration::ZERO),
                ..Options::default()
            },
        )
        .unwrap();
    assert_eq!(
        pool.submit(Operation::AddI32, &[0; 4], Options::default())
            .err(),
        Some(Status::BACKPRESSURE)
    );
    cancelled.cancel();
    let before = pool.wait_for_completion(0, Duration::ZERO);
    unblock.send(()).unwrap();
    assert_ne!(
        pool.wait_for_completion(before, Duration::from_secs(5)),
        before
    );
    let limit = Instant::now() + Duration::from_secs(5);
    while [cancelled.inspect().0, next.inspect().0, expired.inspect().0].contains(&Status::PENDING)
    {
        assert!(Instant::now() < limit);
        thread::yield_now();
    }
    assert_eq!(cancelled.inspect().0, Status::CANCELLED);
    assert_eq!(next.inspect().0, Status::DEPENDENCY);
    assert_eq!(expired.inspect().0, Status::DEADLINE);
    let other = Scheduler::new(1, 1, 128, None).unwrap();
    assert_eq!(
        other
            .submit(
                Operation::AddI32,
                &[0; 4],
                Options {
                    dependency: Some(next),
                    ..Options::default()
                }
            )
            .err(),
        Some(Status::INVALID_HANDLE)
    );
}
