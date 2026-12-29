use crate::{DuplicateCluster, HashedMedia};
use rayon::prelude::*;
use std::collections::HashMap;

struct DisjointSet {
    parent: Vec<usize>,
    rank: Vec<u8>,
}

impl DisjointSet {
    fn new(n: usize) -> Self {
        Self {
            parent: (0..n).collect(),
            rank: vec![0; n],
        }
    }

    fn find(&mut self, mut x: usize) -> usize {
        while self.parent[x] != x {
            self.parent[x] = self.parent[self.parent[x]];
            x = self.parent[x];
        }
        x
    }

    fn union(&mut self, a: usize, b: usize) {
        let ra = self.find(a);
        let rb = self.find(b);
        if ra == rb {
            return;
        }
        if self.rank[ra] < self.rank[rb] {
            self.parent[ra] = rb;
        } else if self.rank[ra] > self.rank[rb] {
            self.parent[rb] = ra;
        } else {
            self.parent[rb] = ra;
            self.rank[ra] += 1;
        }
    }
}

#[inline]
fn hamming_distance(a: i64, b: i64) -> u32 {
    ((a ^ b) as u64).count_ones()
}

#[inline]
fn quality_score(item: &HashedMedia) -> f64 {
    let blur = (item.blur_score.max(0.0) as f64).ln_1p() * 2.0;
    let pixels = ((item.width.max(1) as f64) * (item.height.max(1) as f64)).ln_1p();
    let size = (item.size_bytes.max(1) as f64).ln_1p() * 0.25;
    blur + pixels + size
}

/// Group items with Hamming distance <= `max_hamming_distance`.
/// When `max_time_window_sec` is set, restricts comparisons to nearby timestamps (great for burst shots).
pub fn cluster_duplicates(
    items: &[HashedMedia],
    max_hamming_distance: u32,
    max_time_window_sec: Option<i64>,
) -> Vec<DuplicateCluster> {
    let n = items.len();
    if n < 2 {
        return Vec::new();
    }

    let mut order: Vec<usize> = (0..n).collect();
    order.sort_unstable_by_key(|&i| items[i].date_taken_ms);

    let sorted: Vec<&HashedMedia> = order.iter().map(|&i| &items[i]).collect();
    let window_ms = max_time_window_sec.map(|s| s.saturating_mul(1000));

    let pairs: Vec<(usize, usize)> = (0..n)
        .into_par_iter()
        .flat_map_iter(|i| {
            let a = sorted[i];
            let mut local = Vec::new();
            for (j, b) in sorted.iter().enumerate().skip(i + 1) {
                if let Some(win) = window_ms {
                    if b.date_taken_ms.saturating_sub(a.date_taken_ms) > win {
                        break;
                    }
                }
                if hamming_distance(a.dhash, b.dhash) <= max_hamming_distance {
                    local.push((i, j));
                }
            }
            local
        })
        .collect();

    let mut dsu = DisjointSet::new(n);
    for (i, j) in pairs {
        dsu.union(i, j);
    }

    let mut groups: HashMap<usize, Vec<usize>> = HashMap::new();
    for i in 0..n {
        let root = dsu.find(i);
        groups.entry(root).or_default().push(i);
    }

    let mut clusters: Vec<(i64, DuplicateCluster)> = groups
        .into_values()
        .filter(|members| members.len() >= 2)
        .map(|members| {
            let best_idx = *members
                .iter()
                .max_by(|&&a, &&b| {
                    quality_score(sorted[a])
                        .partial_cmp(&quality_score(sorted[b]))
                        .unwrap_or(std::cmp::Ordering::Equal)
                })
                .unwrap();

            let newest_ts = members
                .iter()
                .map(|&idx| sorted[idx].date_taken_ms)
                .max()
                .unwrap_or(0);

            let mut member_ids: Vec<i64> = members.iter().map(|&idx| sorted[idx].media_id).collect();
            // Put best photo first for convenient display.
            let best_id = sorted[best_idx].media_id;
            member_ids.sort_by_key(|&id| if id == best_id { 0 } else { 1 });

            (
                newest_ts,
                DuplicateCluster {
                    best_media_id: best_id,
                    member_ids,
                },
            )
        })
        .collect();

    clusters.sort_unstable_by_key(|a| std::cmp::Reverse(a.0));
    clusters.into_iter().map(|(_, c)| c).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn media(id: i64, dhash: i64, blur: f32, ts: i64) -> HashedMedia {
        HashedMedia {
            media_id: id,
            dhash,
            blur_score: blur,
            width: 4000,
            height: 3000,
            size_bytes: 2_000_000,
            date_taken_ms: ts,
        }
    }

    #[test]
    fn clusters_similar_hashes_and_selects_sharpest() {
        let items = vec![
            media(1, 0b1010_1010, 40.0, 1000),
            media(2, 0b1010_1011, 250.0, 2000), // 1-bit diff, sharpest
            media(3, 0b1010_1000, 120.0, 3000), // 1-bit diff from #1
            media(4, -1, 300.0, 4000),          // completely different
        ];

        let clusters = cluster_duplicates(&items, 4, None);
        assert_eq!(clusters.len(), 1);
        assert_eq!(clusters[0].best_media_id, 2);
        assert_eq!(clusters[0].member_ids.len(), 3);
    }

    #[test]
    fn time_window_separates_distant_shots() {
        let items = vec![
            media(1, 0b1111_0000, 100.0, 1_000),
            media(2, 0b1111_0000, 150.0, 5_000),           // 4s later -> same burst
            media(3, 0b1111_0000, 200.0, 10_000_000),      // >2h later -> outside 60s window
        ];
        let clusters = cluster_duplicates(&items, 4, Some(60));
        assert_eq!(clusters.len(), 1);
        assert_eq!(clusters[0].member_ids.len(), 2);
    }

    #[test]
    fn handles_one_thousand_items_quickly() {
        let items: Vec<HashedMedia> = (0..1000)
            .map(|i| media(i, (i * 2654435761i64) ^ (i << 17), 100.0, i * 1000))
            .collect();
        let clusters = cluster_duplicates(&items, 4, None);
        assert!(clusters.len() < 1000);
    }
}
