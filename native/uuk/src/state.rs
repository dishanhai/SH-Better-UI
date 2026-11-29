// Author: dishanhai
use crate::handles::Handles;
use std::cmp::Reverse;
use std::collections::{BinaryHeap, HashMap, HashSet, VecDeque};

// A slot belongs to a single immutable schema revision. Java releases its old slot
// on replacement, rollback and teardown; abandoned hosts also register a Cleaner.
static GRAPHS: Handles<Graph> = Handles::new();
const INVALID: i32 = i32::MIN;

struct Graph {
    inputs: Vec<Vec<usize>>,
    dependents: Vec<Vec<usize>>,
}

impl Graph {
    fn new(nodes: usize, edges: &[i32]) -> Option<Self> {
        let (pairs, trailing) = edges.as_chunks::<2>();
        if !trailing.is_empty() {
            return None;
        }
        let mut graph = Self {
            inputs: vec![Vec::new(); nodes],
            dependents: vec![Vec::new(); nodes],
        };
        for edge in pairs {
            let result = usize::try_from(edge[0]).ok()?;
            let input = usize::try_from(edge[1]).ok()?;
            graph.inputs.get_mut(result)?.push(input);
            graph.dependents.get_mut(input)?.push(result);
        }
        Some(graph)
    }

    // The previous schema was acyclic. A cycle introduced by derive must pass
    // through the new result. Preserve breadth-first, input-address ordering.
    fn cycle_from(&self, start: usize) -> Option<Vec<usize>> {
        let mut previous = HashMap::from([(start, start)]);
        let mut pending = VecDeque::from([start]);
        while let Some(node) = pending.pop_front() {
            for &next in &self.inputs[node] {
                if next == start {
                    let mut cycle = vec![start, node];
                    let mut cursor = node;
                    while cursor != start {
                        cursor = previous[&cursor];
                        cycle.push(cursor);
                    }
                    cycle.reverse();
                    return Some(cycle);
                }
                if let std::collections::hash_map::Entry::Vacant(entry) = previous.entry(next) {
                    entry.insert(node);
                    pending.push_back(next);
                }
            }
        }
        None
    }

    fn affected(&self, sources: &[i32]) -> Option<Vec<usize>> {
        let mut pending = Vec::with_capacity(sources.len());
        for &source in sources {
            let node = usize::try_from(source).ok()?;
            if node >= self.inputs.len() {
                return None;
            }
            pending.push(node);
        }
        let mut affected = HashSet::new();
        while let Some(node) = pending.pop() {
            for &next in &self.dependents[node] {
                if affected.insert(next) {
                    pending.push(next);
                }
            }
        }
        let mut incoming = HashMap::with_capacity(affected.len());
        let mut ready = BinaryHeap::new();
        for &node in &affected {
            let count = self.inputs[node]
                .iter()
                .filter(|input| affected.contains(input))
                .count();
            if count == 0 {
                ready.push(Reverse(node));
            }
            incoming.insert(node, count);
        }
        let mut order = Vec::with_capacity(affected.len());
        while let Some(Reverse(node)) = ready.pop() {
            order.push(node);
            for next in &self.dependents[node] {
                if let Some(count) = incoming.get_mut(next) {
                    *count -= 1;
                    if *count == 0 {
                        ready.push(Reverse(*next));
                    }
                }
            }
        }
        Some(order)
    }
}

/// # Safety
/// The pointer identifies `len` writable, aligned i32 words.
#[no_mangle]
pub unsafe extern "C" fn state_open(ptr: *mut i32, len: i32) -> i32 {
    if ptr.is_null() || len < 2 || len as usize > isize::MAX as usize / size_of::<i32>() {
        return INVALID;
    }
    let words = unsafe { std::slice::from_raw_parts_mut(ptr, len as usize) };
    let Ok(nodes) = usize::try_from(words[0]) else {
        return INVALID;
    };
    let Some(graph) = Graph::new(nodes, &words[2..]) else {
        return INVALID;
    };
    if words[1] != -1 {
        let Ok(start) = usize::try_from(words[1]) else {
            return INVALID;
        };
        if start >= nodes {
            return INVALID;
        }
        if let Some(cycle) = graph.cycle_from(start) {
            words[0] = cycle.len() as i32;
            for (word, node) in words[1..].iter_mut().zip(cycle) {
                *word = node as i32;
            }
            return 0;
        }
    }
    GRAPHS.insert(graph)
}

#[no_mangle]
pub extern "C" fn state_close(handle: i32) -> i32 {
    if GRAPHS.remove(handle) {
        0
    } else {
        INVALID
    }
}

/// Returns an affected ordering in place or negates the required buffer length
/// when more space is needed. A short buffer retains its input for retry.
///
/// # Safety
/// The pointer identifies `len` writable, aligned i32 words.
#[no_mangle]
pub unsafe extern "C" fn state_plan(ptr: *mut i32, len: i32) -> i32 {
    if ptr.is_null() || len < 2 || len as usize > isize::MAX as usize / size_of::<i32>() {
        return INVALID;
    }
    let words = unsafe { std::slice::from_raw_parts_mut(ptr, len as usize) };
    let (handle, sources) = (words[0], words[1]);
    if handle <= 0 || sources < 0 || sources > len - 2 {
        return INVALID;
    }
    let Some(Some(order)) = GRAPHS.with(handle, |graph| {
        graph.affected(&words[2..2 + sources as usize])
    }) else {
        return INVALID;
    };
    let count = order.len() as i32;
    if count > len {
        return -count;
    }
    for (word, node) in words.iter_mut().zip(order) {
        *word = node as i32;
    }
    count
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn uses_partial_topology_for_multiple_sources() {
        // 0 <- 5, 1 <- 0 and 6, 2 <- 4. Sources 0 and 4 bypass 5 and 6.
        let graph = Graph::new(7, &[0, 5, 1, 0, 1, 6, 2, 4]).unwrap();
        assert_eq!(graph.affected(&[0, 4]).unwrap(), [1, 2]);
        assert_eq!(graph.affected(&[5, 4]).unwrap(), [0, 1, 2]);
    }

    #[test]
    fn closes_the_shortest_cycle_containing_new_result() {
        let graph = Graph::new(4, &[0, 1, 0, 2, 1, 3, 2, 0, 3, 0]).unwrap();
        assert_eq!(graph.cycle_from(0).unwrap(), [0, 2, 0]);
    }

    #[test]
    fn rejected_schema_never_allocates_and_small_output_can_retry() {
        let mut cyclic = [2, 0, 0, 1, 1, 0];
        assert_eq!(unsafe { state_open(cyclic.as_mut_ptr(), 6) }, 0);
        assert_eq!(&cyclic[..4], &[3, 0, 1, 0]);
        let mut input = [5, 1, 1, 0, 2, 0, 3, 0, 4, 0];
        let handle = unsafe { state_open(input.as_mut_ptr(), 10) };
        let mut short = [handle, 1, 0];
        assert_eq!(unsafe { state_plan(short.as_mut_ptr(), 3) }, -4);
        assert_eq!(short, [handle, 1, 0]);
        let mut output = [handle, 1, 0, 0];
        assert_eq!(unsafe { state_plan(output.as_mut_ptr(), 4) }, 4);
        assert_eq!(output, [1, 2, 3, 4]);
        assert_eq!(state_close(handle), 0);
    }
}
