use image::imageops::FilterType;
use image::GrayImage;
use zune_jpeg::JpegDecoder;

const BLUR_ANALYSIS_DIM: u32 = 128;

/// Decode encoded JPEG/PNG/WebP bytes to grayscale and compute (dHash, Laplacian blur score).
pub fn analyze_encoded_bytes(bytes: &[u8]) -> Result<(i64, f32), String> {
    let gray = decode_to_luma(bytes)?;
    let dhash = compute_dhash(&gray);
    let blur = compute_blur_score(&gray);
    Ok((dhash, blur))
}

/// Fast path for JPEG using zune-jpeg (SIMD accelerated), fallback to `image` crate for PNG/WebP.
fn decode_to_luma(bytes: &[u8]) -> Result<GrayImage, String> {
    if is_jpeg(bytes) {
        if let Ok(gray) = decode_jpeg_luma(bytes) {
            return Ok(gray);
        }
    }

    let dyn_img = image::load_from_memory(bytes).map_err(|e| format!("Decode failed: {e}"))?;
    Ok(dyn_img.to_luma8())
}

fn is_jpeg(bytes: &[u8]) -> bool {
    bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF
}

fn decode_jpeg_luma(bytes: &[u8]) -> Result<GrayImage, String> {
    use zune_jpeg::zune_core::colorspace::ColorSpace;
    use zune_jpeg::zune_core::options::DecoderOptions;

    let options = DecoderOptions::default().jpeg_set_out_colorspace(ColorSpace::Luma);
    let mut decoder = JpegDecoder::new_with_options(bytes, options);
    let pixels = decoder.decode().map_err(|e| format!("JPEG decode error: {e:?}"))?;
    let info = decoder
        .info()
        .ok_or_else(|| "Missing JPEG header info".to_string())?;

    GrayImage::from_raw(info.width as u32, info.height as u32, pixels)
        .ok_or_else(|| "Invalid grayscale buffer dimensions".to_string())
}

/// 64-bit Difference Hash (dHash): resize to 9x8 and compare horizontally adjacent pixels.
pub fn compute_dhash(gray: &GrayImage) -> i64 {
    let small = image::imageops::resize(gray, 9, 8, FilterType::Triangle);
    let mut hash: u64 = 0;

    for y in 0..8u32 {
        for x in 0..8u32 {
            let left = small.get_pixel(x, y)[0];
            let right = small.get_pixel(x + 1, y)[0];
            if left > right {
                hash |= 1u64 << (y * 8 + x);
            }
        }
    }

    hash as i64
}

/// Variance of the 3x3 discrete Laplacian on a normalized 128x128 grayscale image.
/// Higher values indicate sharper images; values below ~60 typically indicate blur.
pub fn compute_blur_score(gray: &GrayImage) -> f32 {
    let resized = image::imageops::resize(
        gray,
        BLUR_ANALYSIS_DIM,
        BLUR_ANALYSIS_DIM,
        FilterType::Triangle,
    );
    let w = resized.width() as usize;
    let h = resized.height() as usize;
    let raw = resized.as_raw();

    if w < 3 || h < 3 {
        return 0.0;
    }

    let mut sum = 0.0f64;
    let mut sum_sq = 0.0f64;
    let count = ((w - 2) * (h - 2)) as f64;

    for y in 1..(h - 1) {
        let row = y * w;
        let up = (y - 1) * w;
        let down = (y + 1) * w;

        for x in 1..(w - 1) {
            let center = raw[row + x] as f64;
            let lap = raw[up + x] as f64
                + raw[down + x] as f64
                + raw[row + x - 1] as f64
                + raw[row + x + 1] as f64
                - 4.0 * center;
            sum += lap;
            sum_sq += lap * lap;
        }
    }

    let mean = sum / count;
    ((sum_sq / count) - (mean * mean)).max(0.0) as f32
}

#[cfg(test)]
mod tests {
    use super::*;
    use image::Luma;

    #[test]
    fn sharp_checkerboard_has_higher_blur_score_than_flat_image() {
        let flat = GrayImage::from_pixel(128, 128, Luma([128]));
        let mut sharp = GrayImage::new(128, 128);
        for y in 0..128 {
            for x in 0..128 {
                let val = if ((x / 4) + (y / 4)) % 2 == 0 { 255 } else { 0 };
                sharp.put_pixel(x, y, Luma([val]));
            }
        }

        let flat_score = compute_blur_score(&flat);
        let sharp_score = compute_blur_score(&sharp);
        assert!(flat_score < 1.0);
        assert!(sharp_score > 1000.0);
    }

    #[test]
    fn identical_gradients_produce_identical_dhash() {
        let mut img_a = GrayImage::new(64, 64);
        let mut img_b = GrayImage::new(128, 128);
        for y in 0..64 {
            for x in 0..64 {
                img_a.put_pixel(x, y, Luma([(x * 4) as u8]));
            }
        }
        for y in 0..128 {
            for x in 0..128 {
                img_b.put_pixel(x, y, Luma([(x * 2) as u8]));
            }
        }

        assert_eq!(compute_dhash(&img_a), compute_dhash(&img_b));
    }

    #[test]
    fn corrupt_or_empty_bytes_return_error_without_panicking() {
        assert!(analyze_encoded_bytes(&[]).is_err());
        assert!(analyze_encoded_bytes(&[0xFF, 0xD8, 0xFF, 0x00, 0x01]).is_err());
    }
}
