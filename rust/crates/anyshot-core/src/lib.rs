//! # anyshot-core
//!
//! Zero-telemetry, ultra-low-latency Rust core engine for **AnyShot**:
//! - Linear-time DFA PII detection & in-place RGBA permanent redaction (`pii`, `image_ops`)
//! - O(1)-per-pixel separable sliding-window blur & 64-bit `dHash` burst duplicate grouping (`image_ops`)
//! - Zero-copy EXIF/chunk metadata stripping for JPEG & PNG (`image_ops`)
//! - Deterministic O(1) per-app capture rule resolver (`rules`)
//! - Optional `full` feature modules: SQLite WAL+FTS5 vault (`storage`), sharded LRU cache (`thumb_cache`),
//!   RK4 damped spring physics (`motion`), and streaming offline ZIP backup (`backup`)

#[cfg(feature = "full")]
pub mod backup;
pub mod image_ops;
pub mod model;
#[cfg(feature = "full")]
pub mod motion;
pub mod pii;
pub mod rules;
#[cfg(feature = "full")]
pub mod storage;
#[cfg(feature = "full")]
pub mod thumb_cache;

pub use model::*;
