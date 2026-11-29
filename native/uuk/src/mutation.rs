// Author: dishanhai
use crate::handles::Handles;
use std::collections::{HashSet, VecDeque};

static JOURNALS: Handles<Journal> = Handles::new();

// IDs are interned by the host for one notification chain, across config and state domains.
#[derive(Default)]
struct Journal {
    active: Vec<i32>,
    waiting: VecDeque<Vec<i32>>,
    delivered: usize,
}

#[no_mangle]
pub extern "C" fn journal_new() -> i32 {
    JOURNALS.insert(Journal::default())
}

#[no_mangle]
pub extern "C" fn journal_drop(handle: i32) -> i32 {
    JOURNALS.remove(handle);
    0
}

// [handle, changed ids...]. On a cycle, return the conflicting id's one-based
// index. Changes in each submitted batch are unique.
#[no_mangle]
pub unsafe extern "C" fn journal_stage(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { std::slice::from_raw_parts(ptr, len as usize) };
    JOURNALS
        .with(words[0], |journal| stage(journal, &words[1..]))
        .expect("closed mutation journal")
}

fn stage(journal: &mut Journal, changes: &[i32]) -> i32 {
    if !journal.active.is_empty() {
        let ancestors: HashSet<_> = journal.active.iter().collect();
        if let Some(index) = changes.iter().position(|id| ancestors.contains(id)) {
            return index as i32 + 1;
        }
    }
    if journal.delivered + journal.waiting.len() >= 64 {
        return -1;
    }
    let mut lineage = journal.active.clone();
    lineage.extend_from_slice(changes);
    journal.waiting.push_back(lineage);
    0
}

#[no_mangle]
pub extern "C" fn journal_next(handle: i32) -> i32 {
    JOURNALS
        .with(handle, |journal| {
            journal.active = journal
                .waiting
                .pop_front()
                .expect("missing notification batch");
            journal.delivered += 1;
        })
        .expect("closed mutation journal");
    0
}

#[no_mangle]
pub unsafe extern "C" fn journal_lineage(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { std::slice::from_raw_parts_mut(ptr, len as usize) };
    JOURNALS
        .with(words[0], |journal| {
            words[..journal.active.len()].copy_from_slice(&journal.active);
            journal.active.len() as i32
        })
        .expect("closed mutation journal")
}
