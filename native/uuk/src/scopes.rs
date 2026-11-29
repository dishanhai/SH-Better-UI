// Author: dishanhai
use crate::handles::Handles;
use std::collections::{BTreeMap, BTreeSet};

static TREES: Handles<ScopeTree> = Handles::new();

#[derive(Default)]
struct Node {
    parent: i64,
    owner_module: i64,
    children: BTreeSet<i64>,
    mounts: BTreeSet<i64>,
}

#[derive(Default)]
struct ScopeTree {
    nodes: BTreeMap<i64, Node>,
    // Word 0 is the count. The remainder is a parent-first list of generations.
    closure: Vec<i64>,
}

impl ScopeTree {
    fn within(&self, mut node: i64, ancestor: i64) -> bool {
        while node != 0 {
            if node == ancestor {
                return true;
            }
            node = self.nodes[&node].parent;
        }
        false
    }

    fn collect(&mut self, root: i64) {
        let mut result = std::mem::take(&mut self.closure);
        result.clear();
        result.extend([0, root]);
        let mut seen = BTreeSet::from([root]);
        let mut i = 1;
        while i < result.len() {
            let node = &self.nodes[&result[i]];
            result.extend(node.children.iter().copied().filter(|id| seen.insert(*id)));
            for &id in &node.mounts {
                // A mount already in this native subtree belongs at its physical depth.
                if !self.within(id, root) && seen.insert(id) {
                    result.push(id);
                }
            }
            i += 1;
        }
        result[0] = (result.len() - 1) as i64;
        self.closure = result;
    }

    fn detach(&mut self, id: i64) {
        if let Some(node) = self.nodes.remove(&id) {
            if let Some(parent) = self.nodes.get_mut(&node.parent) {
                parent.children.remove(&id);
            }
            if let Some(module) = self.nodes.get_mut(&node.owner_module) {
                module.mounts.remove(&id);
            }
        }
    }
}

// A Java ScopeLifecycle owns one tree. Explicit engine close or its Cleaner releases it.
#[no_mangle]
pub extern "C" fn scope_new() -> i32 {
    TREES.insert(ScopeTree::default())
}

#[no_mangle]
pub extern "C" fn scope_drop(tree: i32) -> i32 {
    TREES.remove(tree);
    0
}

#[no_mangle]
pub extern "C" fn scope_add(tree: i32, id: i64, parent: i64, owner_module: i64) -> i32 {
    TREES
        .with(tree, |tree| {
            if parent != 0 {
                tree.nodes.get_mut(&parent).unwrap().children.insert(id);
            }
            if owner_module != 0 {
                tree.nodes.get_mut(&owner_module).unwrap().mounts.insert(id);
            }
            tree.nodes.insert(
                id,
                Node {
                    parent,
                    owner_module,
                    ..Node::default()
                },
            );
        })
        .expect("closed scope tree");
    0
}

#[no_mangle]
pub extern "C" fn scope_closure(tree: i32, root: i64) -> *const i64 {
    TREES
        .with(tree, |tree| {
            tree.collect(root);
            tree.closure.as_ptr()
        })
        .expect("closed scope tree")
}

#[no_mangle]
pub unsafe extern "C" fn scope_detach(ptr: *mut i32, len: i32) -> i32 {
    let words = unsafe { std::slice::from_raw_parts(ptr, len as usize) };
    TREES
        .with(words[0], |tree| {
            for pair in words[1..].as_chunks::<2>().0 {
                tree.detach(crate::read_i64(pair[0], pair[1]));
            }
        })
        .expect("closed scope tree");
    0
}
