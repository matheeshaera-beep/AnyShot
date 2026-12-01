use parking_lot::Mutex;
use std::collections::{HashMap, VecDeque};
use std::sync::Arc;

#[derive(Debug, Clone)]
pub struct CachedThumbnail {
    pub width: u32,
    pub height: u32,
    pub rgba: Arc<[u8]>,
}

/// Byte-bounded LRU thumbnail cache with O(1) lookup and deterministic eviction.
pub struct ThumbnailLruCache {
    max_bytes: usize,
    inner: Mutex<LruInner>,
}

struct LruInner {
    current_bytes: usize,
    map: HashMap<String, CachedThumbnail>,
    order: VecDeque<String>,
}

impl ThumbnailLruCache {
    pub fn new(max_bytes: usize) -> Self {
        Self {
            max_bytes: max_bytes.max(1024 * 1024),
            inner: Mutex::new(LruInner {
                current_bytes: 0,
                map: HashMap::with_capacity(64),
                order: VecDeque::with_capacity(64),
            }),
        }
    }

    pub fn get(&self, key: &str) -> Option<CachedThumbnail> {
        let mut guard = self.inner.lock();
        let entry = guard.map.get(key)?.clone();
        if let Some(pos) = guard.order.iter().position(|k| k == key) {
            if let Some(k) = guard.order.remove(pos) {
                guard.order.push_back(k);
            }
        }
        Some(entry)
    }

    pub fn insert(&self, key: String, thumb: CachedThumbnail) {
        let size = thumb.rgba.len();
        let mut guard = self.inner.lock();

        if let Some(old) = guard.map.remove(&key) {
            guard.current_bytes = guard.current_bytes.saturating_sub(old.rgba.len());
            if let Some(pos) = guard.order.iter().position(|k| k == &key) {
                guard.order.remove(pos);
            }
        }

        while guard.current_bytes + size > self.max_bytes {
            let Some(oldest) = guard.order.pop_front() else {
                break;
            };
            if let Some(removed) = guard.map.remove(&oldest) {
                guard.current_bytes = guard.current_bytes.saturating_sub(removed.rgba.len());
            }
        }

        guard.current_bytes += size;
        guard.order.push_back(key.clone());
        guard.map.insert(key, thumb);
    }

    pub fn clear(&self) {
        let mut guard = self.inner.lock();
        guard.map.clear();
        guard.order.clear();
        guard.current_bytes = 0;
    }

    pub fn current_bytes(&self) -> usize {
        self.inner.lock().current_bytes
    }
}
