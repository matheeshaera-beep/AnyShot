use crate::model::HudPosition;
use crate::pii::{RectI32, RedactionStyle};

/// Computes a 64-bit perceptual difference hash (`dHash`) directly from an RGBA8888 pixel buffer.
///
/// Resamples the image into a 9x8 luminance grid using fast integer area sampling, then compares
/// adjacent horizontal luminance pairs (`lum[x] > lum[x + 1]`) to produce a 64-bit fingerprint
/// in microseconds with zero heap allocation.
pub fn compute_dhash_rgba(rgba: &[u8], width: u32, height: u32) -> Option<u64> {
    let expected = (width as usize).checked_mul(height as usize).and_then(|n| n.checked_mul(4));
    if width < 9 || height < 8 || expected.map_or(true, |n| rgba.len() < n) {
        return None;
    }

    let mut grid = [0u32; 9 * 8];
    let w = width as usize;
    let h = height as usize;

    for gy in 0..8usize {
        let y0 = gy * h / 8;
        let y1 = ((gy + 1) * h / 8).max(y0 + 1).min(h);
        for gx in 0..9usize {
            let x0 = gx * w / 9;
            let x1 = ((gx + 1) * w / 9).max(x0 + 1).min(w);
            let mut sum: u64 = 0;
            let mut count: u64 = 0;
            // Stride by 2 on large screenshots for 4x speed while preserving dHash accuracy
            let y_step = ((y1 - y0) / 8).max(1);
            let x_step = ((x1 - x0) / 8).max(1);
            let mut y = y0;
            while y < y1 {
                let row_base = y * w * 4;
                let mut x = x0;
                while x < x1 {
                    let idx = row_base + x * 4;
                    let r = rgba[idx] as u64;
                    let g = rgba[idx + 1] as u64;
                    let b = rgba[idx + 2] as u64;
                    // Rec.601 integer luminance: 77*R + 150*G + 29*B (scaled by 256)
                    sum += 77 * r + 150 * g + 29 * b;
                    count += 1;
                    x += x_step;
                }
                y += y_step;
            }
            grid[gy * 9 + gx] = (sum / count.max(1)) as u32;
        }
    }

    let mut hash: u64 = 0;
    let mut bit: u32 = 0;
    for gy in 0..8 {
        let row = gy * 9;
        for gx in 0..8 {
            if grid[row + gx] > grid[row + gx + 1] {
                hash |= 1u64 << bit;
            }
            bit += 1;
        }
    }
    Some(hash)
}

/// Hardware-accelerated POPCNT Hamming distance between two 64-bit `dHash` fingerprints.
#[inline]
pub const fn hamming_distance(a: u64, b: u64) -> u32 {
    (a ^ b).count_ones()
}

/// Groups burst duplicate screenshots whose `dHash` Hamming distance is `<= max_distance` (default 6).
/// Returns clusters with at least 2 items, preserving input order (newest first).
pub fn group_burst_duplicates(items: &[(i64, u64)], max_distance: u32) -> Vec<Vec<i64>> {
    let mut visited = vec![false; items.len()];
    let mut clusters: Vec<Vec<i64>> = Vec::new();

    for i in 0..items.len() {
        if visited[i] {
            continue;
        }
        let (id_i, hash_i) = items[i];
        let mut group = vec![id_i];
        visited[i] = true;

        for j in (i + 1)..items.len() {
            if !visited[j] && hamming_distance(hash_i, items[j].1) <= max_distance {
                visited[j] = true;
                group.push(items[j].0);
            }
        }
        if group.len() >= 2 {
            clusters.push(group);
        }
    }
    clusters
}

/// Applies permanent blackout or mosaic pixelation **in-place** directly on an RGBA8888 buffer.
/// Zero intermediate bitmap allocations.
pub fn redact_rgba_in_place(
    rgba: &mut [u8],
    width: u32,
    height: u32,
    regions: &[RectI32],
    style: RedactionStyle,
) {
    let w = width as i32;
    let h = height as i32;
    let expected = (width as usize).checked_mul(height as usize).and_then(|n| n.checked_mul(4));
    if w <= 0 || h <= 0 || expected.map_or(true, |n| rgba.len() < n) {
        return;
    }

    for &raw in regions {
        let left = raw.left.clamp(0, w);
        let top = raw.top.clamp(0, h);
        let right = raw.right.clamp(0, w);
        let bottom = raw.bottom.clamp(0, h);
        let rw = right - left;
        let rh = bottom - top;
        if rw <= 1 || rh <= 1 {
            continue;
        }

        match style {
            RedactionStyle::Blackout => {
                for y in top..bottom {
                    let row_start = ((y as usize) * (width as usize) + (left as usize)) * 4;
                    let row_end = row_start + (rw as usize) * 4;
                    for px in rgba[row_start..row_end].chunks_exact_mut(4) {
                        px[0] = 0;
                        px[1] = 0;
                        px[2] = 0;
                        px[3] = 255;
                    }
                }
            }
            RedactionStyle::Pixelate => {
                let block = (rw.min(rh) / 4).max(10) as usize;
                let mut by = top as usize;
                let bottom_u = bottom as usize;
                let left_u = left as usize;
                let right_u = right as usize;
                let stride = width as usize;

                while by < bottom_u {
                    let by_end = (by + block).min(bottom_u);
                    let mut bx = left_u;
                    while bx < right_u {
                        let bx_end = (bx + block).min(right_u);
                        let mut r_sum: u32 = 0;
                        let mut g_sum: u32 = 0;
                        let mut b_sum: u32 = 0;
                        let mut count: u32 = 0;

                        for y in by..by_end {
                            let row = y * stride;
                            for x in bx..bx_end {
                                let i = (row + x) * 4;
                                r_sum += rgba[i] as u32;
                                g_sum += rgba[i + 1] as u32;
                                b_sum += rgba[i + 2] as u32;
                                count += 1;
                            }
                        }

                        let inv = count.max(1);
                        let r_avg = (r_sum / inv) as u8;
                        let g_avg = (g_sum / inv) as u8;
                        let b_avg = (b_sum / inv) as u8;

                        for y in by..by_end {
                            let row = y * stride;
                            for x in bx..bx_end {
                                let i = (row + x) * 4;
                                rgba[i] = r_avg;
                                rgba[i + 1] = g_avg;
                                rgba[i + 2] = b_avg;
                                rgba[i + 3] = 255;
                            }
                        }
                        bx = bx_end;
                    }
                    by = by_end;
                }
            }
        }
    }
}

/// Ultra-fast **O(1)-per-pixel** sliding-window separable box blur (3 passes approximate Gaussian).
/// Replaces naive O(w*h*r) nested blur loops for sub-millisecond HUD frosted-glass backdrops.
pub fn fast_separable_blur_rgba(
    rgba: &mut [u8],
    width: usize,
    height: usize,
    radius: usize,
    passes: usize,
) {
    let expected = width.checked_mul(height).and_then(|n| n.checked_mul(4));
    if width < 2 || height < 2 || radius == 0 || expected.map_or(true, |n| rgba.len() < n) {
        return;
    }
    let mut temp = vec![0u8; width * height * 4];
    let r = radius.min(width.min(height) - 1);
    let diam = (2 * r + 1) as u32;

    for _ in 0..passes.max(1) {
        // Horizontal sliding-window pass: rgba -> temp
        for y in 0..height {
            let row = y * width * 4;
            let mut r_acc: u32 = (rgba[row] as u32) * (r as u32 + 1);
            let mut g_acc: u32 = (rgba[row + 1] as u32) * (r as u32 + 1);
            let mut b_acc: u32 = (rgba[row + 2] as u32) * (r as u32 + 1);

            for ix in 1..=r {
                let idx = row + ix.min(width - 1) * 4;
                r_acc += rgba[idx] as u32;
                g_acc += rgba[idx + 1] as u32;
                b_acc += rgba[idx + 2] as u32;
            }

            for x in 0..width {
                let dst = row + x * 4;
                temp[dst] = (r_acc / diam) as u8;
                temp[dst + 1] = (g_acc / diam) as u8;
                temp[dst + 2] = (b_acc / diam) as u8;
                temp[dst + 3] = rgba[dst + 3];

                let add_x = (x + r + 1).min(width - 1);
                let sub_x = x.saturating_sub(r);
                let add_i = row + add_x * 4;
                let sub_i = row + sub_x * 4;
                r_acc = r_acc + rgba[add_i] as u32 - rgba[sub_i] as u32;
                g_acc = g_acc + rgba[add_i + 1] as u32 - rgba[sub_i + 1] as u32;
                b_acc = b_acc + rgba[add_i + 2] as u32 - rgba[sub_i + 2] as u32;
            }
        }

        // Vertical sliding-window pass: temp -> rgba
        for x in 0..width {
            let col = x * 4;
            let mut r_acc: u32 = (temp[col] as u32) * (r as u32 + 1);
            let mut g_acc: u32 = (temp[col + 1] as u32) * (r as u32 + 1);
            let mut b_acc: u32 = (temp[col + 2] as u32) * (r as u32 + 1);

            for iy in 1..=r {
                let idx = iy.min(height - 1) * width * 4 + col;
                r_acc += temp[idx] as u32;
                g_acc += temp[idx + 1] as u32;
                b_acc += temp[idx + 2] as u32;
            }

            for y in 0..height {
                let dst = y * width * 4 + col;
                rgba[dst] = (r_acc / diam) as u8;
                rgba[dst + 1] = (g_acc / diam) as u8;
                rgba[dst + 2] = (b_acc / diam) as u8;
                rgba[dst + 3] = temp[dst + 3];

                let add_y = (y + r + 1).min(height - 1);
                let sub_y = y.saturating_sub(r);
                let add_i = add_y * width * 4 + col;
                let sub_i = sub_y * width * 4 + col;
                r_acc = r_acc + temp[add_i] as u32 - temp[sub_i] as u32;
                g_acc = g_acc + temp[add_i + 1] as u32 - temp[sub_i + 1] as u32;
                b_acc = b_acc + temp[add_i + 2] as u32 - temp[sub_i + 2] as u32;
            }
        }
    }
}

/// Builds a 1/4-scale (capped at 96px longest edge) frosted-glass HUD backdrop crop from a screenshot.
pub fn build_hud_blur_backdrop(
    src_rgba: &[u8],
    src_w: usize,
    src_h: usize,
    hud_pos: HudPosition,
) -> Option<(Vec<u8>, usize, usize)> {
    let expected = src_w.checked_mul(src_h).and_then(|n| n.checked_mul(4));
    if src_w < 8 || src_h < 8 || expected.map_or(true, |n| src_rgba.len() < n) {
        return None;
    }

    let (crop_l, crop_t, crop_w, crop_h) = match hud_pos {
        HudPosition::BottomDock => {
            let l = ((src_w as f32) * 0.04).round() as usize;
            let w = ((src_w as f32) * 0.92).round().max(1.0) as usize;
            let h = ((src_h as f32) * 0.18).round().max(1.0) as usize;
            (l.min(src_w - 1), src_h.saturating_sub(h), w.min(src_w - l), h.min(src_h))
        }
        HudPosition::TopIsland => {
            let l = ((src_w as f32) * 0.04).round() as usize;
            let w = ((src_w as f32) * 0.92).round().max(1.0) as usize;
            let h = ((src_h as f32) * 0.18).round().max(1.0) as usize;
            (l.min(src_w - 1), 0, w.min(src_w - l), h.min(src_h))
        }
        HudPosition::RightVertical => {
            let w = ((src_w as f32) * 0.22).round().max(1.0) as usize;
            let t = ((src_h as f32) * 0.26).round() as usize;
            let h = ((src_h as f32) * 0.58).round().max(1.0) as usize;
            (src_w.saturating_sub(w), t.min(src_h - 1), w.min(src_w), h.min(src_h - t))
        }
    };

    let longest = crop_w.max(crop_h).max(1) as f32;
    let scale = (96.0 / longest).min(1.0);
    let dst_w = ((crop_w as f32 * scale).round() as usize).max(16);
    let dst_h = ((crop_h as f32 * scale).round() as usize).max(16);

    let mut out = vec![0u8; dst_w * dst_h * 4];
    for dy in 0..dst_h {
        let sy = crop_t + (dy * crop_h / dst_h).min(crop_h - 1);
        for dx in 0..dst_w {
            let sx = crop_l + (dx * crop_w / dst_w).min(crop_w - 1);
            let si = (sy * src_w + sx) * 4;
            let di = (dy * dst_w + dx) * 4;
            out[di..di + 4].copy_from_slice(&src_rgba[si..si + 4]);
        }
    }

    fast_separable_blur_rgba(&mut out, dst_w, dst_h, 5, 3);
    Some((out, dst_w, dst_h))
}

/// Zero-recompression JPEG EXIF/XMP/Comment metadata stripper.
/// Removes `APP1` (EXIF/XMP), `APP2` (ICC optional kept), `APP13` (IPTC), and `COM` segments
/// while leaving compressed image entropy data byte-for-byte intact.
pub fn strip_jpeg_metadata(jpeg_bytes: &[u8]) -> Vec<u8> {
    if jpeg_bytes.len() < 4 || jpeg_bytes[0] != 0xFF || jpeg_bytes[1] != 0xD8 {
        return jpeg_bytes.to_vec();
    }

    let mut out = Vec::with_capacity(jpeg_bytes.len());
    out.extend_from_slice(&[0xFF, 0xD8]); // SOI
    let mut i = 2;

    while i + 1 < jpeg_bytes.len() {
        if jpeg_bytes[i] != 0xFF {
            out.extend_from_slice(&jpeg_bytes[i..]);
            break;
        }
        // Skip fill 0xFF bytes
        while i < jpeg_bytes.len() && jpeg_bytes[i] == 0xFF {
            i += 1;
        }
        if i >= jpeg_bytes.len() {
            break;
        }
        let marker = jpeg_bytes[i];
        i += 1;

        // Start of Scan (0xDA) or End of Image (0xD9): copy remainder verbatim
        if marker == 0xDA || marker == 0xD9 {
            out.push(0xFF);
            out.push(marker);
            out.extend_from_slice(&jpeg_bytes[i..]);
            break;
        }

        // Standalone markers without length
        if (0xD0..=0xD8).contains(&marker) || marker == 0x01 {
            out.push(0xFF);
            out.push(marker);
            continue;
        }

        if i + 1 >= jpeg_bytes.len() {
            break;
        }
        let seg_len = u16::from_be_bytes([jpeg_bytes[i], jpeg_bytes[i + 1]]) as usize;
        if seg_len < 2 || i + seg_len > jpeg_bytes.len() {
            out.push(0xFF);
            out.push(marker);
            out.extend_from_slice(&jpeg_bytes[i..]);
            break;
        }

        // Strip APP1 (EXIF/XMP = 0xE1), APP13 (IPTC = 0xED), COM (0xFE)
        let should_strip = matches!(marker, 0xE1 | 0xED | 0xFE);
        if !should_strip {
            out.push(0xFF);
            out.push(marker);
            out.extend_from_slice(&jpeg_bytes[i..i + seg_len]);
        }
        i += seg_len;
    }

    out
}

/// Zero-decode PNG ancillary metadata chunk stripper.
/// Removes `tEXt`, `iTXt`, `zTXt`, `eXIf`, and `tIME` chunks while copying all other chunks
/// (`IHDR`, `PLTE`, `IDAT`, `IEND`, `sRGB`, `iCCP`, `gAMA`, `pHYs`, `tRNS`, etc.) byte-for-byte.
/// Returns the input unchanged if the PNG signature is invalid or any chunk is truncated/malformed.
pub fn strip_png_metadata(png_bytes: &[u8]) -> Vec<u8> {
    const PNG_SIG: [u8; 8] = [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A];
    if png_bytes.len() < 8 || png_bytes[..8] != PNG_SIG {
        return png_bytes.to_vec();
    }

    let mut out = Vec::with_capacity(png_bytes.len());
    out.extend_from_slice(&PNG_SIG);
    let mut pos: usize = 8;

    while pos < png_bytes.len() {
        let Some(header_end) = pos.checked_add(8) else {
            return png_bytes.to_vec();
        };
        if header_end > png_bytes.len() {
            return png_bytes.to_vec();
        }

        let data_len = u32::from_be_bytes([
            png_bytes[pos],
            png_bytes[pos + 1],
            png_bytes[pos + 2],
            png_bytes[pos + 3],
        ]) as usize;
        let chunk_type = &png_bytes[pos + 4..pos + 8];

        let Some(chunk_end) = pos.checked_add(12).and_then(|v| v.checked_add(data_len)) else {
            return png_bytes.to_vec();
        };
        if chunk_end > png_bytes.len() {
            return png_bytes.to_vec();
        }

        let is_metadata = matches!(
            chunk_type,
            b"tEXt" | b"iTXt" | b"zTXt" | b"eXIf" | b"tIME"
        );
        if !is_metadata {
            out.extend_from_slice(&png_bytes[pos..chunk_end]);
        }

        pos = chunk_end;
        if chunk_type == b"IEND" {
            break;
        }
    }

    out
}

/// Computes fast strided Rec.601 mean luminance in [0.0, 1.0] from an RGBA8888 buffer.
/// Ignores fully transparent pixels (alpha == 0) so unpainted voids never skew luminance to 0.0.
pub fn compute_mean_luminance_rgba(rgba: &[u8], width: u32, height: u32) -> f32 {
    let expected = (width as usize).checked_mul(height as usize).and_then(|n| n.checked_mul(4));
    if width == 0 || height == 0 || expected.map_or(true, |n| rgba.len() < n) {
        return 0.5;
    }
    let w = width as usize;
    let h = height as usize;
    let step_x = (w / 32).max(1);
    let step_y = (h / 32).max(1);
    let mut sum: u64 = 0;
    let mut count: u64 = 0;
    let mut y = 0;
    while y < h {
        let row = y * w * 4;
        let mut x = 0;
        while x < w {
            let i = row + x * 4;
            if rgba[i + 3] > 8 {
                sum += 77 * (rgba[i] as u64) + 150 * (rgba[i + 1] as u64) + 29 * (rgba[i + 2] as u64);
                count += 1;
            }
            x += step_x;
        }
        y += step_y;
    }
    if count == 0 {
        return 0.5;
    }
    ((sum as f64) / (count as f64 * 256.0 * 255.0)).clamp(0.0, 1.0) as f32
}

/// Single-call area-sampled downscale + optional O(1) separable multi-pass blur for
/// floating-bar glass backdrops. Zero intermediate JVM allocations.
pub fn downscale_and_blur_rgba(
    rgba: &[u8],
    src_w: u32,
    src_h: u32,
    dst_w: u32,
    dst_h: u32,
    blur_radius: u32,
    blur_passes: u32,
) -> Option<Vec<u8>> {
    let expected = (src_w as usize).checked_mul(src_h as usize).and_then(|n| n.checked_mul(4))?;
    if src_w < 2 || src_h < 2 || dst_w < 2 || dst_h < 2 || rgba.len() < expected {
        return None;
    }
    let out_len = (dst_w as usize).checked_mul(dst_h as usize)?.checked_mul(4)?;
    let mut out = vec![0u8; out_len];
    let sw = src_w as usize;
    let sh = src_h as usize;
    let dw = dst_w as usize;
    let dh = dst_h as usize;

    for dy in 0..dh {
        let sy0 = dy * sh / dh;
        let sy1 = ((dy + 1) * sh / dh).max(sy0 + 1).min(sh);
        let y_step = ((sy1 - sy0) / 4).max(1);
        for dx in 0..dw {
            let sx0 = dx * sw / dw;
            let sx1 = ((dx + 1) * sw / dw).max(sx0 + 1).min(sw);
            let x_step = ((sx1 - sx0) / 4).max(1);
            let mut r_sum: u32 = 0;
            let mut g_sum: u32 = 0;
            let mut b_sum: u32 = 0;
            let mut cnt: u32 = 0;
            let mut y = sy0;
            while y < sy1 {
                let row = y * sw * 4;
                let mut x = sx0;
                while x < sx1 {
                    let i = row + x * 4;
                    r_sum += rgba[i] as u32;
                    g_sum += rgba[i + 1] as u32;
                    b_sum += rgba[i + 2] as u32;
                    cnt += 1;
                    x += x_step;
                }
                y += y_step;
            }
            let inv = cnt.max(1);
            let oi = (dy * dw + dx) * 4;
            out[oi] = (r_sum / inv) as u8;
            out[oi + 1] = (g_sum / inv) as u8;
            out[oi + 2] = (b_sum / inv) as u8;
            out[oi + 3] = 255;
        }
    }

    if blur_radius > 0 && blur_passes > 0 {
        fast_separable_blur_rgba(&mut out, dw, dh, blur_radius as usize, blur_passes as usize);
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn dhash_identical_images_have_zero_distance() {
        let mut img = vec![0u8; 64 * 64 * 4];
        for y in 0..64 {
            for x in 0..64 {
                let i = (y * 64 + x) * 4;
                img[i] = (x * 4) as u8;
                img[i + 1] = (y * 4) as u8;
                img[i + 2] = 120;
                img[i + 3] = 255;
            }
        }
        let h1 = compute_dhash_rgba(&img, 64, 64).unwrap();
        let h2 = compute_dhash_rgba(&img, 64, 64).unwrap();
        assert_eq!(hamming_distance(h1, h2), 0);
    }

    #[test]
    fn blackout_redaction_zeroes_region() {
        let mut img = vec![200u8; 32 * 32 * 4];
        redact_rgba_in_place(
            &mut img,
            32,
            32,
            &[RectI32::new(4, 4, 12, 12)],
            RedactionStyle::Blackout,
        );
        let inside = (6 * 32 + 6) * 4;
        assert_eq!(&img[inside..inside + 4], &[0, 0, 0, 255]);
        let outside = (1 * 32 + 1) * 4;
        assert_eq!(img[outside], 200);
    }

    #[test]
    fn strips_exif_app1_segment() {
        let fake_jpeg = vec![
            0xFF, 0xD8, // SOI
            0xFF, 0xE1, 0x00, 0x06, b'E', b'x', b'i', b'f', // APP1 EXIF
            0xFF, 0xDA, 0x00, 0x02, 0x12, 0x34, 0xFF, 0xD9, // SOS + data + EOI
        ];
        let stripped = strip_jpeg_metadata(&fake_jpeg);
        assert_eq!(
            stripped,
            vec![0xFF, 0xD8, 0xFF, 0xDA, 0x00, 0x02, 0x12, 0x34, 0xFF, 0xD9]
        );
    }

    #[test]
    fn luminance_ignores_transparent_voids() {
        let transparent = vec![0u8; 16 * 16 * 4];
        assert!((compute_mean_luminance_rgba(&transparent, 16, 16) - 0.5).abs() < 0.01);
        let mut white = vec![255u8; 16 * 16 * 4];
        for px in white.chunks_exact_mut(4) {
            px[3] = 255;
        }
        assert!(compute_mean_luminance_rgba(&white, 16, 16) > 0.98);
    }

    #[test]
    fn downscale_and_blur_produces_exact_dimensions() {
        let img = vec![180u8; 64 * 64 * 4];
        let out = downscale_and_blur_rgba(&img, 64, 64, 16, 16, 2, 2).unwrap();
        assert_eq!(out.len(), 16 * 16 * 4);
        assert_eq!(out[3], 255);
    }

    fn make_png_chunk(chunk_type: &[u8; 4], data: &[u8]) -> Vec<u8> {
        let mut chunk = Vec::with_capacity(12 + data.len());
        chunk.extend_from_slice(&(data.len() as u32).to_be_bytes());
        chunk.extend_from_slice(chunk_type);
        chunk.extend_from_slice(data);
        chunk.extend_from_slice(&[0xDE, 0xAD, 0xBE, 0xEF]); // dummy CRC for structural test
        chunk
    }

    #[test]
    fn strip_png_metadata_removes_ancillary_chunks_and_preserves_image_chunks() {
        let sig = [0x89u8, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A];
        let ihdr = make_png_chunk(b"IHDR", &[0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0]);
        let srgb = make_png_chunk(b"sRGB", &[0]);
        let text = make_png_chunk(b"tEXt", b"Software\0AnyShot");
        let itxt = make_png_chunk(b"iTXt", b"Comment\0\0\0\0\0secret");
        let ztxt = make_png_chunk(b"zTXt", b"Author\0\0compressed");
        let exif = make_png_chunk(b"eXIf", b"Exif\0\0GPS");
        let time = make_png_chunk(b"tIME", &[0x07, 0xEA, 12, 2, 10, 0, 0]);
        let idat = make_png_chunk(b"IDAT", &[1, 2, 3, 4, 5, 6]);
        let iend = make_png_chunk(b"IEND", &[]);

        let mut png = Vec::new();
        png.extend_from_slice(&sig);
        png.extend_from_slice(&ihdr);
        png.extend_from_slice(&srgb);
        png.extend_from_slice(&text);
        png.extend_from_slice(&itxt);
        png.extend_from_slice(&ztxt);
        png.extend_from_slice(&exif);
        png.extend_from_slice(&time);
        png.extend_from_slice(&idat);
        png.extend_from_slice(&iend);

        let cleaned = strip_png_metadata(&png);

        let mut expected = Vec::new();
        expected.extend_from_slice(&sig);
        expected.extend_from_slice(&ihdr);
        expected.extend_from_slice(&srgb);
        expected.extend_from_slice(&idat);
        expected.extend_from_slice(&iend);

        assert_eq!(cleaned, expected);
    }

    #[test]
    fn strip_png_metadata_handles_invalid_and_truncated_inputs_safely() {
        let non_png = b"not a png file".to_vec();
        assert_eq!(strip_png_metadata(&non_png), non_png);

        let empty: Vec<u8> = Vec::new();
        assert_eq!(strip_png_metadata(&empty), empty);

        // Valid signature + truncated chunk header
        let truncated_hdr = vec![0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00];
        assert_eq!(strip_png_metadata(&truncated_hdr), truncated_hdr);

        // Valid signature + chunk declaring huge length (overflow / out-of-bounds guard)
        let overflow_len = vec![
            0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A,
            0xFF, 0xFF, 0xFF, 0xFF, b't', b'E', b'X', b't',
        ];
        assert_eq!(strip_png_metadata(&overflow_len), overflow_len);
    }
}
