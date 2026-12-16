use crate::{Result, Status};

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Bounds {
    pub left: f32,
    pub top: f32,
    pub right: f32,
    pub bottom: f32,
}

impl Bounds {
    fn valid(self) -> bool {
        self.left.is_finite()
            && self.top.is_finite()
            && self.right.is_finite()
            && self.bottom.is_finite()
            && self.left < self.right
            && self.top < self.bottom
    }
}

/// Immutable broad-phase index for read-heavy 2D hit tests and overlap queries.
pub struct SpatialIndex {
    entries: Vec<(Bounds, u32)>,
}

impl SpatialIndex {
    pub fn new(mut entries: Vec<(Bounds, u32)>) -> Result<Self> {
        if entries.iter().any(|(bounds, _)| !bounds.valid()) {
            return Err(Status::INVALID_ARGUMENT);
        }
        entries.sort_unstable_by(|a, b| a.0.left.total_cmp(&b.0.left).then(a.1.cmp(&b.1)));
        Ok(Self { entries })
    }

    pub fn point(&self, x: f32, y: f32) -> impl Iterator<Item = u32> + '_ {
        let end = self.entries.partition_point(|(bounds, _)| bounds.left <= x);
        self.entries[..end].iter().filter_map(move |(bounds, id)| {
            (x < bounds.right && y >= bounds.top && y < bounds.bottom).then_some(*id)
        })
    }

    pub fn overlapping(&self, area: Bounds) -> impl Iterator<Item = u32> + '_ {
        let end = if area.valid() {
            self.entries
                .partition_point(|(bounds, _)| bounds.left < area.right)
        } else {
            0
        };
        self.entries[..end].iter().filter_map(move |(bounds, id)| {
            (area.left < bounds.right && area.top < bounds.bottom && bounds.top < area.bottom)
                .then_some(*id)
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn point_and_region_use_half_open_bounds() {
        let index = SpatialIndex::new(vec![
            (
                Bounds {
                    left: 2.0,
                    top: 0.0,
                    right: 3.0,
                    bottom: 1.0,
                },
                42,
            ),
            (
                Bounds {
                    left: 0.0,
                    top: 0.0,
                    right: 2.0,
                    bottom: 1.0,
                },
                13,
            ),
        ])
        .unwrap();
        assert_eq!(index.point(2.0, 0.0).collect::<Vec<_>>(), [42]);
        assert_eq!(index.point(2.0, 1.0).count(), 0);
        assert_eq!(
            index
                .overlapping(Bounds {
                    left: 1.0,
                    top: 0.0,
                    right: 2.0,
                    bottom: 1.0
                })
                .collect::<Vec<_>>(),
            [13]
        );
    }
}
