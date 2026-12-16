use crate::{Operation, Result, Status, abi::*, compute};
use std::ops::Range;

#[derive(Debug, Eq, PartialEq)]
pub struct Failure {
    pub index: Option<u32>,
    pub status: Status,
}

struct Command {
    operation: Operation,
    input: Range<usize>,
    output: Range<usize>,
    parameter: i32,
    parallel: bool,
}

fn word(bytes: &[u8], offset: u32) -> u32 {
    let offset = offset as usize;
    u32::from_le_bytes(bytes[offset..offset + 4].try_into().unwrap())
}

fn range(bytes: &[u8], offset: u32, length: u32) -> Result<Range<usize>> {
    let start = word(bytes, offset) as usize;
    let end = start
        .checked_add(word(bytes, length) as usize)
        .ok_or(Status::INVALID_ARGUMENT)?;
    Ok(start..end)
}

fn decode(bytes: &[u8], index: u32, data: &mut [u8]) -> Result<Command> {
    let dependency = word(bytes, COMMAND_DEPENDENCY_OFFSET);
    let flags = word(bytes, COMMAND_FLAGS_OFFSET);
    if (dependency != u32::MAX && dependency >= index) || flags & !COMMAND_PARALLEL != 0 {
        return Err(Status::INVALID_ARGUMENT);
    }
    let operation = Operation::try_from(word(bytes, COMMAND_OPERATION_OFFSET))?;
    let input = range(bytes, COMMAND_INPUT_OFFSET, COMMAND_INPUT_LENGTH_OFFSET)?;
    let output = range(bytes, COMMAND_OUTPUT_OFFSET, COMMAND_OUTPUT_LENGTH_OFFSET)?;
    compute::split_io(data, input.clone(), output.clone())?;
    if output.len() < operation.output_bytes(input.len())? {
        return Err(Status::BUFFER_TOO_SMALL);
    }
    Ok(Command {
        operation,
        input,
        output,
        parameter: word(bytes, COMMAND_PARAMETER_OFFSET) as i32,
        parallel: flags & COMMAND_PARALLEL != 0,
    })
}

pub fn execute(
    program: &[u8],
    data: &mut [u8],
    pool: Option<&rayon::ThreadPool>,
) -> std::result::Result<(), Failure> {
    let header = || Failure {
        index: None,
        status: Status::INVALID_ARGUMENT,
    };
    let (header_bytes, commands) = program
        .split_at_checked(COMMAND_HEADER_BYTES as usize)
        .ok_or_else(header)?;
    let (count, stride) = (
        word(header_bytes, COMMAND_COUNT_OFFSET) as usize,
        COMMAND_BYTES as usize,
    );
    if word(header_bytes, COMMAND_MAGIC_OFFSET) != COMMAND_MAGIC
        || word(header_bytes, COMMAND_VERSION_OFFSET) != PROTOCOL_VERSION
        || word(header_bytes, COMMAND_RESERVED_OFFSET) != 0
        || count.checked_mul(stride) != Some(commands.len())
    {
        return Err(header());
    }
    // Validate the whole program before mutating data; decoding again avoids a per-batch allocation.
    for (index, record) in commands.chunks_exact(stride).enumerate() {
        decode(record, index as u32, data).map_err(|status| Failure {
            index: Some(index as u32),
            status,
        })?;
    }
    for (index, record) in commands.chunks_exact(stride).enumerate() {
        let error = |status| Failure {
            index: Some(index as u32),
            status,
        };
        let command = decode(record, index as u32, data).map_err(error)?;
        let (input, output) =
            compute::split_io(data, command.input, command.output).map_err(error)?;
        compute::execute_controlled(
            command.operation,
            input,
            output,
            command.parameter,
            pool.filter(|_| command.parallel),
            || Ok(()),
        )
        .map_err(error)?;
    }
    Ok(())
}
