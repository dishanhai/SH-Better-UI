// Author: dishanhai
use std::cmp::Reverse;
use std::collections::{BTreeSet, BinaryHeap};

/// Resolves module dependencies. Node indices follow the Java UiId ordering.
/// Input: node, required-edge and optional-edge counts, then phases, required
/// (consumer, provider) pairs and optional pairs in declaration order.
/// On success the buffer starts with sorted nodes followed by one skip flag
/// per optional edge; a positive return is the length of a closed cycle path.
///
/// # Safety
/// The caller supplies a writable, aligned allocation of `len` i32 words.
#[no_mangle]
pub unsafe extern "C" fn graph_resolve(ptr: *mut i32, len: i32) -> i32 {
    if ptr.is_null() || len < 3 || len as usize > isize::MAX as usize / size_of::<i32>() {
        return -1;
    }
    let words = unsafe { std::slice::from_raw_parts_mut(ptr, len as usize) };
    resolve(words).unwrap_or(-1)
}

fn resolve(words: &mut [i32]) -> Option<i32> {
    let nodes = usize::try_from(*words.first()?).ok()?;
    let required = usize::try_from(*words.get(1)?).ok()?;
    let optional = usize::try_from(*words.get(2)?).ok()?;
    let phase_end = 3usize.checked_add(nodes)?;
    let required_end = phase_end.checked_add(required.checked_mul(2)?)?;
    if required_end.checked_add(optional.checked_mul(2)?)? != words.len() {
        return None;
    }
    let phases = &words[3..phase_end];
    let mut edges = vec![BTreeSet::new(); nodes];
    for pair in words[phase_end..required_end].as_chunks::<2>().0 {
        let (consumer, provider) = endpoints(pair, nodes)?;
        edges[consumer].insert(provider);
    }

    let mut skipped = Vec::with_capacity(optional);
    let mut order = sort(phases, &edges);
    if order.is_ok() {
        let mut changed = false;
        for pair in words[required_end..].as_chunks::<2>().0 {
            let (consumer, provider) = endpoints(pair, nodes)?;
            let mut skip = false;
            if !edges[consumer].contains(&provider) {
                skip = reaches(&edges, provider, consumer);
                if !skip {
                    edges[consumer].insert(provider);
                    changed = true;
                }
            }
            skipped.push(i32::from(skip));
        }
        if changed {
            order = sort(phases, &edges);
        }
    }

    let (indices, cycle_length) = match order {
        Ok(indices) => {
            words[nodes..nodes + optional].copy_from_slice(&skipped);
            (indices, 0)
        }
        Err(cycle) => {
            let len = cycle.len() as i32;
            (cycle, len)
        }
    };
    for (word, index) in words.iter_mut().zip(indices) {
        *word = index as i32;
    }
    Some(cycle_length)
}

fn endpoints(pair: &[i32], nodes: usize) -> Option<(usize, usize)> {
    let consumer = usize::try_from(pair[0]).ok()?;
    let provider = usize::try_from(pair[1]).ok()?;
    (consumer < nodes && provider < nodes).then_some((consumer, provider))
}

struct Requirements<'a> {
    dependencies: &'a [i32],
    capabilities: Vec<&'a [i32]>,
}

fn count(input: &mut &[i32]) -> Option<usize> {
    let (first, rest) = input.split_first()?;
    *input = rest;
    usize::try_from(*first).ok()
}

fn indices<'a>(input: &mut &'a [i32], len: usize, nodes: usize) -> Option<&'a [i32]> {
    let result = input.get(..len)?;
    if result
        .iter()
        .any(|&index| index < 0 || index as usize >= nodes)
    {
        return None;
    }
    *input = &input[len..];
    Some(result)
}

fn stop_order(mut input: &[i32]) -> Option<Vec<usize>> {
    let nodes = count(&mut input)?;
    let target = count(&mut input)?;
    if target >= nodes || nodes > input.len() / 2 {
        return None;
    }
    let mut requirements = Vec::with_capacity(nodes);
    for _ in 0..nodes {
        let dependency_count = count(&mut input)?;
        let capability_count = count(&mut input)?;
        let dependencies = indices(&mut input, dependency_count, nodes)?;
        if capability_count > input.len() {
            return None;
        }
        let mut capabilities = Vec::with_capacity(capability_count);
        for _ in 0..capability_count {
            let offers = count(&mut input)?;
            capabilities.push(indices(&mut input, offers, nodes)?);
        }
        requirements.push(Requirements {
            dependencies,
            capabilities,
        });
    }
    if !input.is_empty() {
        return None;
    }
    let mut removed = vec![false; nodes];
    removed[target] = true;
    let mut order = vec![target];
    loop {
        // Named dependencies see earlier removals immediately; capability offers
        // are a publication frozen at the start of this pass.
        let previous_size = order.len();
        let snapshot = removed.clone();
        for (node, requirement) in requirements.iter().enumerate() {
            if removed[node] {
                continue;
            }
            let missing_dependency = requirement
                .dependencies
                .iter()
                .any(|&id| removed[id as usize]);
            let missing_capability = requirement
                .capabilities
                .iter()
                .any(|offers| offers.iter().all(|&id| snapshot[id as usize]));
            if missing_dependency || missing_capability {
                removed[node] = true;
                order.push(node);
            }
        }
        if previous_size == order.len() {
            return Some(order);
        }
    }
}

/// # Safety
/// The caller supplies a writable, aligned allocation of `len` i32 words.
#[no_mangle]
pub unsafe extern "C" fn graph_stop_order(ptr: *mut i32, len: i32) -> i32 {
    if ptr.is_null() || len < 2 || len as usize > isize::MAX as usize / size_of::<i32>() {
        return -1;
    }
    let words = unsafe { std::slice::from_raw_parts_mut(ptr, len as usize) };
    let Some(order) = stop_order(words) else {
        return -1;
    };
    let count = order.len() as i32;
    for (word, index) in words.iter_mut().zip(order) {
        *word = index as i32;
    }
    count
}

fn reaches(edges: &[BTreeSet<usize>], from: usize, target: usize) -> bool {
    let mut visited = vec![false; edges.len()];
    let mut pending = vec![from];
    while let Some(node) = pending.pop() {
        if node == target {
            return true;
        }
        if !visited[node] {
            visited[node] = true;
            pending.extend(edges[node].iter().copied());
        }
    }
    false
}

fn sort(phases: &[i32], edges: &[BTreeSet<usize>]) -> Result<Vec<usize>, Vec<usize>> {
    let mut incoming: Vec<_> = edges.iter().map(BTreeSet::len).collect();
    let mut dependents = vec![Vec::new(); edges.len()];
    let mut ready = BinaryHeap::new();
    for (consumer, providers) in edges.iter().enumerate() {
        if providers.is_empty() {
            ready.push(Reverse((phases[consumer], consumer)));
        }
        for &provider in providers {
            dependents[provider].push(consumer);
        }
    }
    let mut sorted = Vec::with_capacity(edges.len());
    while let Some(Reverse((_, node))) = ready.pop() {
        sorted.push(node);
        for &dependent in &dependents[node] {
            incoming[dependent] -= 1;
            if incoming[dependent] == 0 {
                ready.push(Reverse((phases[dependent], dependent)));
            }
        }
    }
    let Some(mut next) = incoming.iter().position(|&count| count > 0) else {
        return Ok(sorted);
    };

    // Follow the lowest remaining provider from the lowest blocked module,
    // dropping any non-cyclic prefix from the diagnostic path.
    let mut path = Vec::new();
    let mut visited_at = vec![None; edges.len()];
    loop {
        if let Some(start) = visited_at[next] {
            path.push(next);
            return Err(path.split_off(start));
        }
        visited_at[next] = Some(path.len());
        path.push(next);
        next = *edges[next]
            .iter()
            .find(|&&node| incoming[node] > 0)
            .expect("a blocked module has an unresolved provider");
    }
}

#[cfg(test)]
mod tests {
    use super::{resolve, stop_order};

    #[test]
    fn withdrawal_freezes_capabilities_for_one_pass_but_sees_immediate_named_losses() {
        // Node 1 needs 0, 2 needs a capability from 1, 3 needs 1, 4 needs a
        // capability from 0, and 5 accepts 0 or the independent provider 6.
        let words = [
            7, 0, 0, 0, 1, 0, 0, 0, 1, 1, 1, 1, 0, 1, 0, 1, 1, 0, 0, 1, 2, 0, 6, 0, 0,
        ];
        assert_eq!(stop_order(&words).unwrap(), [0, 1, 3, 4, 2]);
    }

    #[test]
    fn excludes_blocked_prefix_from_cycle() {
        let mut words = [3, 3, 0, 1, 1, 1, 0, 1, 1, 2, 2, 1];
        assert_eq!(resolve(&mut words), Some(3));
        assert_eq!(&words[..3], &[1, 2, 1]);
    }

    #[test]
    fn applies_optional_edges_in_order_and_keeps_duplicates() {
        let mut words = [3, 0, 4, 2, 1, 0, 0, 1, 1, 2, 2, 0, 0, 1];
        assert_eq!(resolve(&mut words), Some(0));
        assert_eq!(&words[..7], &[2, 1, 0, 0, 0, 1, 0]);
    }

    #[test]
    fn ready_modules_are_ordered_by_phase_then_id() {
        let mut words = [4, 0, 0, 2, 1, 0, 1];
        assert_eq!(resolve(&mut words), Some(0));
        assert_eq!(&words[..4], &[2, 1, 3, 0]);
    }

    #[test]
    fn accepts_empty_graph_and_rejects_malformed_edges() {
        assert_eq!(resolve(&mut [0, 0, 0]), Some(0));
        assert_eq!(resolve(&mut [1, 1, 0, 1, 0, 1]), None);
        assert_eq!(resolve(&mut [2, 0, 0]), None);
    }
}
