//! Image analysis and near-duplicate clustering exposed to Kotlin via UniFFI.

mod analysis;
mod clustering;

use rayon::prelude::*;
#[cfg(unix)]
use std::io::Read;

uniffi::setup_scaffolding!();

#[derive(Debug, Clone, uniffi::Record)]
pub struct ImageFdInput {
    pub media_id: i64,
    /// Detached Unix file descriptor from Android ParcelFileDescriptor.detachFd().
    pub fd: i32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ImageEncodedInput {
    pub media_id: i64,
    /// Encoded JPEG/PNG/WebP bytes (e.g. thumbnail bytes from Android ContentResolver).
    pub bytes: Vec<u8>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct ImageAnalysisResult {
    pub media_id: i64,
    pub dhash: Option<i64>,
    pub blur_score: Option<f32>,
    pub error: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct HashedMedia {
    pub media_id: i64,
    pub dhash: i64,
    pub blur_score: f32,
    pub width: i32,
    pub height: i32,
    pub size_bytes: i64,
    pub date_taken_ms: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DuplicateCluster {
    pub best_media_id: i64,
    pub member_ids: Vec<i64>,
}

/// Returns the version of the native Rust analysis engine.
#[uniffi::export]
pub fn engine_version() -> String {
    format!("rust-gallery-core/{}", env!("CARGO_PKG_VERSION"))
}

/// Analyze a batch of encoded image byte buffers (JPEG/PNG/WebP) in parallel using rayon.
#[uniffi::export]
pub fn analyze_encoded_batch(inputs: Vec<ImageEncodedInput>) -> Vec<ImageAnalysisResult> {
    inputs
        .into_par_iter()
        .map(|input| match analysis::analyze_encoded_bytes(&input.bytes) {
            Ok((dhash, blur_score)) => ImageAnalysisResult {
                media_id: input.media_id,
                dhash: Some(dhash),
                blur_score: Some(blur_score),
                error: None,
            },
            Err(err) => ImageAnalysisResult {
                media_id: input.media_id,
                dhash: None,
                blur_score: None,
                error: Some(err),
            },
        })
        .collect()
}

/// Analyze a batch of Android ParcelFileDescriptor raw fds directly without JVM byte copies.
/// Takes ownership of each fd and closes it automatically upon completion.
#[uniffi::export]
pub fn analyze_fd_batch(inputs: Vec<ImageFdInput>) -> Vec<ImageAnalysisResult> {
    inputs
        .into_par_iter()
        .map(|input| analyze_single_fd(input.media_id, input.fd))
        .collect()
}

#[cfg(unix)]
fn analyze_single_fd(media_id: i64, fd: i32) -> ImageAnalysisResult {
    use std::fs::File;
    use std::os::fd::FromRawFd;

    if fd < 0 {
        return ImageAnalysisResult {
            media_id,
            dhash: None,
            blur_score: None,
            error: Some("Invalid file descriptor".to_string()),
        };
    }

    // SAFETY: Caller passes an owned detached fd from ParcelFileDescriptor.detachFd().
    let mut file = unsafe { File::from_raw_fd(fd) };
    let mut buf = Vec::new();
    if let Err(e) = file.read_to_end(&mut buf) {
        return ImageAnalysisResult {
            media_id,
            dhash: None,
            blur_score: None,
            error: Some(format!("Failed reading fd: {e}")),
        };
    }

    match analysis::analyze_encoded_bytes(&buf) {
        Ok((dhash, blur_score)) => ImageAnalysisResult {
            media_id,
            dhash: Some(dhash),
            blur_score: Some(blur_score),
            error: None,
        },
        Err(err) => ImageAnalysisResult {
            media_id,
            dhash: None,
            blur_score: None,
            error: Some(err),
        },
    }
}

#[cfg(not(unix))]
fn analyze_single_fd(media_id: i64, _fd: i32) -> ImageAnalysisResult {
    ImageAnalysisResult {
        media_id,
        dhash: None,
        blur_score: None,
        error: Some("Raw fd analysis is only supported on Unix/Android targets".to_string()),
    }
}

/// Cluster visually similar/duplicate photos using 64-bit Hamming distance (XOR + POPCNT).
#[uniffi::export]
pub fn find_duplicate_clusters(
    items: Vec<HashedMedia>,
    max_hamming_distance: i32,
    max_time_window_sec: Option<i64>,
) -> Vec<DuplicateCluster> {
    let clamped = max_hamming_distance.max(0) as u32;
    clustering::cluster_duplicates(&items, clamped, max_time_window_sec)
}
