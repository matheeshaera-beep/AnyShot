//! # anyshot-core
//!
//! Zero-telemetry, ultra-low-latency Rust core engine for **AnyShot**:
//! - Linear-time DFA PII detection & in-place RGBA permanent redaction (`pii`, `image_ops`)
//! - O(1)-per-pixel separable sliding-window blur & 64-bit `dHash` burst duplicate grouping (`image_ops`)
//! - Zero-copy EXIF metadata stripping for JPEG/PNG (`image_ops`)
//! - SQLite WAL + mmap + FTS5 BM25 full-text search vault (`storage`)
//! - Sharded byte-bounded LRU thumbnail cache (`thumb_cache`)
//! - Deterministic O(1) per-app capture rule resolver (`rules`)
//! - Frame-rate-independent RK4 damped spring physics for 120Hz–240Hz UI (`motion`)
//! - Streaming offline ZIP backup & restore (`backup`)

pub mod backup;
pub mod image_ops;
pub mod model;
pub mod motion;
pub mod pii;
pub mod rules;
pub mod storage;
pub mod thumb_cache;

pub use model::*;
