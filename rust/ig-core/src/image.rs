//! Network -> decoded -> resized -> ARGB_8888 pipeline with a bounded disk
//! cache. Kotlin receives a `[u32 width][u32 height][pixels]` blob and hands it
//! straight to `Bitmap.copyPixelsFromBuffer`, so image work stays in Rust and
//! the shell does no decoding.

use std::io::Cursor;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

use crate::error::{Error, Result};
use crate::http::HttpClient;
use crate::util::{read_bounded, sha256_hex, write_atomic};

const MAX_PX_CEILING: u32 = 2048;
const MAX_ENTRY_BYTES: u64 = 32 * 1024 * 1024;
const CACHE_BUDGET_BYTES: u64 = 256 * 1024 * 1024;

pub struct ImageCache {
    dir: PathBuf,
    budget: u64,
}

impl ImageCache {
    pub fn new(dir: PathBuf) -> Result<Self> {
        std::fs::create_dir_all(&dir)?;
        Ok(Self {
            dir,
            budget: CACHE_BUDGET_BYTES,
        })
    }

    pub(crate) fn fetch(&self, http: &HttpClient, url: &str, max_px: u32) -> Result<Vec<u8>> {
        if url.len() > 4096 || !(url.starts_with("https://") || url.starts_with("http://")) {
            return Err(Error::Invalid("image url rejected".into()));
        }
        let max_px = max_px.clamp(64, MAX_PX_CEILING);
        let key = sha256_hex(format!("{url}|{max_px}").as_bytes());
        let path = self.dir.join(format!("{key}.argb"));
        if let Some(blob) = self.read_valid(&path) {
            return Ok(blob);
        }
        let source = http.get_bytes(url)?;
        let blob = process(&source, max_px)?;
        // A cache write failure is not a render failure; the caller still gets
        // the pixels. The OS cache dir is evictable by definition.
        let _ = write_atomic(&path, &blob);
        self.prune();
        Ok(blob)
    }

    fn read_valid(&self, path: &Path) -> Option<Vec<u8>> {
        let blob = read_bounded(path, MAX_ENTRY_BYTES)?;
        if blob.len() < 8 {
            let _ = std::fs::remove_file(path);
            return None;
        }
        let width = u32::from_le_bytes(blob[0..4].try_into().ok()?);
        let height = u32::from_le_bytes(blob[4..8].try_into().ok()?);
        let expected = 8usize.checked_add(
            (width as usize)
                .checked_mul(height as usize)?
                .checked_mul(4)?,
        )?;
        if width == 0
            || height == 0
            || width > MAX_PX_CEILING
            || height > MAX_PX_CEILING
            || blob.len() != expected
        {
            let _ = std::fs::remove_file(path);
            return None;
        }
        Some(blob)
    }

    /// Bound the cache by oldest mtime. Scans at most 4096 entries so a hostile
    /// or huge cache directory cannot turn eviction into a stall.
    fn prune(&self) {
        let Ok(entries) = std::fs::read_dir(&self.dir) else {
            return;
        };
        let mut files = Vec::new();
        let mut total = 0u64;
        for entry in entries.flatten().take(4096) {
            let path = entry.path();
            if path.extension().and_then(|e| e.to_str()) != Some("argb") {
                continue;
            }
            let Ok(meta) = entry.metadata() else { continue };
            if !meta.is_file() {
                continue;
            }
            total = total.saturating_add(meta.len());
            let modified = meta.modified().unwrap_or(UNIX_EPOCH);
            files.push((modified, meta.len(), path));
        }
        if total <= self.budget {
            return;
        }
        files.sort_by_key(|(modified, _, _)| *modified);
        let target = self.budget.saturating_mul(85) / 100;
        for (_, len, path) in files {
            if total <= target {
                break;
            }
            if std::fs::remove_file(&path).is_ok() {
                total = total.saturating_sub(len);
            }
        }
    }
}

/// Decode, downscale to `max_px` on the long edge, return little-endian
/// ARGB_8888 with an 8-byte dimension header. Never upscales.
fn process(source: &[u8], max_px: u32) -> Result<Vec<u8>> {
    let mut reader = image::ImageReader::new(Cursor::new(source))
        .with_guessed_format()
        .map_err(|error| Error::Image(error.to_string()))?;
    let mut limits = image::Limits::default();
    limits.max_image_width = Some(8192);
    limits.max_image_height = Some(8192);
    limits.max_alloc = Some(256 * 1024 * 1024);
    reader.limits(limits);
    let decoded = reader
        .decode()
        .map_err(|error| Error::Image(error.to_string()))?;
    let rgba = decoded.to_rgba8();
    let (width, height) = rgba.dimensions();
    if width == 0 || height == 0 {
        return Err(Error::Image("zero-sized image".into()));
    }

    let rgba = if width.max(height) > max_px {
        let scale = max_px as f32 / width.max(height) as f32;
        let target_w = ((width as f32 * scale).round() as u32).max(1);
        let target_h = ((height as f32 * scale).round() as u32).max(1);
        image::imageops::resize(
            &rgba,
            target_w,
            target_h,
            image::imageops::FilterType::Triangle,
        )
    } else {
        rgba
    };
    let (width, height) = rgba.dimensions();
    let pixel_bytes = (width as usize)
        .checked_mul(height as usize)
        .and_then(|pixels| pixels.checked_mul(4))
        .ok_or_else(|| Error::Image("image dimensions overflow".into()))?;
    if pixel_bytes > MAX_ENTRY_BYTES as usize - 8 {
        return Err(Error::Image("image exceeds entry ceiling".into()));
    }

    let mut out = Vec::with_capacity(8 + pixel_bytes);
    out.extend_from_slice(&width.to_le_bytes());
    out.extend_from_slice(&height.to_le_bytes());
    for pixel in rgba.chunks_exact(4) {
        let argb = ((pixel[3] as u32) << 24)
            | ((pixel[0] as u32) << 16)
            | ((pixel[1] as u32) << 8)
            | (pixel[2] as u32);
        out.extend_from_slice(&argb.to_le_bytes());
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn decodes_and_downscales_to_argb() {
        let image = image::RgbaImage::from_pixel(8, 4, image::Rgba([10, 20, 30, 255]));
        let mut source = Vec::new();
        image::DynamicImage::ImageRgba8(image)
            .write_to(&mut Cursor::new(&mut source), image::ImageFormat::Png)
            .unwrap();

        let blob = process(&source, 4).unwrap();
        let width = u32::from_le_bytes(blob[0..4].try_into().unwrap());
        let height = u32::from_le_bytes(blob[4..8].try_into().unwrap());
        assert_eq!((width, height), (4, 2));
        assert_eq!(blob.len(), 8 + 4 * 2 * 4);
        let first = u32::from_le_bytes(blob[8..12].try_into().unwrap());
        assert_eq!(first, 0xFF0A141E);
    }

    #[test]
    fn rejects_garbage() {
        assert!(process(b"not an image", 512).is_err());
    }
}
