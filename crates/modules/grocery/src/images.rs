//! Checks photos before they are stored, and makes small copies of them. The content comes from a user, so
//! it can be anything.

use std::io::Cursor;
use std::panic::catch_unwind;

use image::codecs::jpeg::JpegEncoder;
use image::imageops::FilterType;
use image::metadata::Orientation;
use image::{DynamicImage, ImageDecoder, ImageFormat, ImageReader, Limits, Rgb, RgbImage};

use crate::texts::{self, Text};

/// Pixels of the longer side.
pub(crate) const MAX_IMAGE_SIZE: u32 = 2048;
/// A camera makes at most some ten. Each one is a pass over the whole image.
const MAX_JPEG_SCANS: usize = 100;
const MAX_GIF_FRAMES: usize = 1000;
/// Enough for the largest image with 16 bits for each color.
const MAX_DECODED: u64 = 64 * 1024 * 1024;
const JPEG_QUALITY: u8 = 80;

pub(crate) const JPEG: &str = "image/jpeg";

/// The type is found by the first bytes, never by what the client tells.
fn format(content: &[u8]) -> Option<ImageFormat> {
    match content {
        [0xFF, 0xD8, 0xFF, ..] => Some(ImageFormat::Jpeg),
        [0x89, b'P', b'N', b'G', b'\r', b'\n', 0x1A, b'\n', ..] => Some(ImageFormat::Png),
        [b'G', b'I', b'F', b'8', b'7' | b'9', b'a', ..] => Some(ImageFormat::Gif),
        [
            b'R',
            b'I',
            b'F',
            b'F',
            _,
            _,
            _,
            _,
            b'W',
            b'E',
            b'B',
            b'P',
            ..,
        ] => Some(ImageFormat::WebP),
        _ => None,
    }
}

/// The type of an image that can be stored. Only reads its headers.
pub(crate) fn check(content: &[u8]) -> Result<&'static str, &'static Text> {
    let unsupported = &texts::UNSUPPORTED_TYPE;
    let format = format(content).ok_or(unsupported)?;
    let size = match format {
        ImageFormat::Gif => gif_size(content),
        // A damaged header must not end the request in another way.
        _ => catch_unwind(|| {
            let reader = ImageReader::with_format(Cursor::new(content), format);
            reader.into_dimensions().ok()
        })
        .ok()
        .flatten(),
    };
    let (width, height) = size.ok_or(unsupported)?;
    if width.max(height) > MAX_IMAGE_SIZE {
        return Err(&texts::IMAGE_TOO_LARGE);
    }
    if width == 0 || height == 0 {
        return Err(unsupported);
    }
    if format == ImageFormat::Jpeg && jpeg_scans(content).is_none_or(|scans| scans > MAX_JPEG_SCANS)
    {
        return Err(unsupported);
    }
    Ok(format.to_mime_type())
}

/// Reads the parts of a file one after another, `None` at its end.
struct Parts<'a>(&'a [u8]);

impl Parts<'_> {
    fn byte(&mut self) -> Option<u8> {
        let (first, rest) = self.0.split_first()?;
        self.0 = rest;
        Some(*first)
    }

    fn skip(&mut self, count: usize) -> Option<()> {
        self.0 = self.0.get(count..)?;
        Some(())
    }

    /// As in a GIF, the other formats have the higher byte first.
    fn number(&mut self) -> Option<u32> {
        Some(u32::from(u16::from_le_bytes([self.byte()?, self.byte()?])))
    }

    fn gif_colors(&mut self, flags: u8) -> Option<()> {
        if flags & 0x80 == 0 {
            return Some(());
        }
        self.skip(3 << ((flags & 7) + 1))
    }

    fn gif_blocks(&mut self) -> Option<()> {
        loop {
            match self.byte()? {
                0 => return Some(()),
                length => self.skip(length.into())?,
            }
        }
    }
}

/// Large enough for the image and for each of its frames, which can be larger. `None` if it is damaged or
/// has too many frames.
fn gif_size(content: &[u8]) -> Option<(u32, u32)> {
    let mut parts = Parts(content.get(6..)?);
    let (mut width, mut height) = (parts.number()?, parts.number()?);
    let flags = parts.byte()?;
    parts.skip(2)?;
    parts.gif_colors(flags)?;
    let mut frames = 0;
    loop {
        match parts.byte() {
            // The end is sometimes missing.
            None | Some(0x3B) => return (frames > 0).then_some((width, height)),
            Some(0x21) => {
                parts.skip(1)?;
                parts.gif_blocks()?;
            }
            Some(0x2C) => {
                frames += 1;
                if frames > MAX_GIF_FRAMES {
                    return None;
                }
                let (left, top) = (parts.number()?, parts.number()?);
                width = width.max(left + parts.number()?);
                height = height.max(top + parts.number()?);
                let flags = parts.byte()?;
                parts.gif_colors(flags)?;
                parts.skip(1)?;
                parts.gif_blocks()?;
            }
            Some(_) => return None,
        }
    }
}

/// `None` if it is damaged, more than the maximum if there are too many.
fn jpeg_scans(content: &[u8]) -> Option<usize> {
    let mut parts = Parts(content.get(2..)?);
    let mut scans = 0;
    let marker = |parts: &mut Parts| loop {
        match parts.byte()? {
            0xFF => {}
            marker => return Some(marker),
        }
    };
    let mut next = None;
    loop {
        let current = match next.take() {
            Some(current) => current,
            None if parts.byte()? == 0xFF => marker(&mut parts)?,
            None => return None,
        };
        match current {
            0xD9 => return Some(scans),
            // These have no content.
            0x01 | 0xD0..=0xD7 => continue,
            _ => {}
        }
        let length = usize::from(u16::from_be_bytes([parts.byte()?, parts.byte()?]));
        parts.skip(length.checked_sub(2)?)?;
        if current != 0xDA {
            continue;
        }
        scans += 1;
        if scans > MAX_JPEG_SCANS {
            return Some(scans);
        }
        while next.is_none() {
            if parts.byte()? == 0xFF {
                // Others are part of the image.
                next = marker(&mut parts).filter(|marker| !matches!(marker, 0 | 0xD0..=0xD7));
            }
        }
    }
}

/// A JPEG whose longer side has at most this size, without transparency. `None` if the image can not be
/// read.
pub(crate) fn scaled(content: &[u8], size: u32) -> Option<Vec<u8>> {
    catch_unwind(|| try_scaled(content, size)).ok().flatten()
}

fn try_scaled(content: &[u8], size: u32) -> Option<Vec<u8>> {
    let mut reader = ImageReader::with_format(Cursor::new(content), format(content)?);
    let mut limits = Limits::default();
    limits.max_image_width = Some(MAX_IMAGE_SIZE);
    limits.max_image_height = Some(MAX_IMAGE_SIZE);
    limits.max_alloc = Some(MAX_DECODED);
    reader.limits(limits);
    let mut decoder = reader.into_decoder().ok()?;
    // The copy does not have the information of the camera anymore.
    let orientation = decoder.orientation().unwrap_or(Orientation::NoTransforms);
    let image = DynamicImage::from_decoder(decoder).ok()?;
    let mut image = DynamicImage::from(on_white(image));
    if image.width().max(image.height()) > size {
        image = image.resize(size, size, FilterType::Triangle);
    }
    image.apply_orientation(orientation);
    let mut copy = Vec::new();
    let encoder = JpegEncoder::new_with_quality(&mut copy, JPEG_QUALITY);
    image.write_with_encoder(encoder).ok()?;
    Some(copy)
}

fn on_white(image: DynamicImage) -> RgbImage {
    if !image.color().has_alpha() {
        return image.into_rgb8();
    }
    let image = image.into_rgba8();
    RgbImage::from_fn(image.width(), image.height(), |x, y| {
        let [red, green, blue, alpha] = image.get_pixel(x, y).0;
        let mix = |color: u8| {
            let (color, alpha) = (u32::from(color), u32::from(alpha));
            ((color * alpha + 255 * (255 - alpha)) / 255) as u8
        };
        Rgb([mix(red), mix(green), mix(blue)])
    })
}

#[cfg(test)]
pub(crate) mod tests {
    use image::{Rgba, RgbaImage};

    use super::*;

    /// Red on the left and green on the right.
    pub(crate) fn image(width: u32, height: u32, format: ImageFormat) -> Vec<u8> {
        let image = RgbImage::from_fn(width, height, |x, _| {
            Rgb(if x < width / 2 {
                [255, 0, 0]
            } else {
                [0, 255, 0]
            })
        });
        encoded(&image.into(), format)
    }

    fn encoded(image: &DynamicImage, format: ImageFormat) -> Vec<u8> {
        let mut content = Cursor::new(Vec::new());
        image.write_to(&mut content, format).unwrap();
        content.into_inner()
    }

    fn decoded(content: &[u8]) -> RgbImage {
        assert_eq!(format(content), Some(ImageFormat::Jpeg));
        image::load_from_memory(content).unwrap().into_rgb8()
    }

    fn is_like(pixel: &Rgb<u8>, color: [u8; 3]) -> bool {
        pixel.0.iter().zip(color).all(|(a, b)| a.abs_diff(b) < 40)
    }

    const ALL: [(ImageFormat, &str); 4] = [
        (ImageFormat::Jpeg, "image/jpeg"),
        (ImageFormat::Png, "image/png"),
        (ImageFormat::Gif, "image/gif"),
        (ImageFormat::WebP, "image/webp"),
    ];

    #[test]
    fn accepts_images_up_to_the_maximal_size() {
        for (format, content_type) in ALL {
            assert_eq!(check(&image(2048, 2, format)), Ok(content_type));
            for (width, height) in [(2049, 2), (2, 2049)] {
                let error = check(&image(width, height, format)).unwrap_err();
                assert_eq!(error, &texts::IMAGE_TOO_LARGE, "{format:?}");
            }
        }
    }

    #[test]
    fn rejects_what_is_no_image() {
        let mut others = vec![
            Vec::new(),
            b"<svg xmlns=\"http://www.w3.org/2000/svg\"/>".to_vec(),
            b"RIFF\x04\0\0\0WAVE".to_vec(),
            b"BM".to_vec(),
        ];
        for (format, _) in ALL {
            others.push(image(8, 8, format)[..13].to_vec());
        }
        let jpeg = image(8, 8, ImageFormat::Jpeg);
        others.push(jpeg[..jpeg.len() - 2].to_vec());
        for content in others {
            assert_eq!(
                check(&content),
                Err(&texts::UNSUPPORTED_TYPE),
                "{content:?}"
            );
        }
    }

    #[test]
    fn rejects_a_jpeg_with_too_many_scans() {
        let jpeg = image(8, 8, ImageFormat::Jpeg);
        let start = jpeg
            .windows(2)
            .position(|bytes| bytes == [0xFF, 0xDA])
            .unwrap();
        let (header, scan) = jpeg[..jpeg.len() - 2].split_at(start);
        let with_scans = |count| [header, &scan.repeat(count), &[0xFF, 0xD9]].concat();
        assert_eq!(check(&with_scans(100)), Ok("image/jpeg"));
        assert_eq!(check(&with_scans(101)), Err(&texts::UNSUPPORTED_TYPE));
    }

    #[test]
    fn checks_all_frames_of_a_gif() {
        let gif = |frames: usize, left: u16| {
            let mut content = b"GIF89a\x08\0\x08\0\0\0\0".to_vec();
            // Says something about the next frame.
            content.extend(b"\x21\xF9\x04\0\0\0\0\0");
            for _ in 0..frames {
                content.push(0x2C);
                content.extend(left.to_le_bytes());
                content.extend(b"\0\0\x08\0\x08\0\0\x02\x02\x44\x01\0");
            }
            content.push(0x3B);
            content
        };
        assert_eq!(check(&gif(1000, 2040)), Ok("image/gif"));
        assert_eq!(check(&gif(1001, 0)), Err(&texts::UNSUPPORTED_TYPE));
        assert_eq!(check(&gif(0, 0)), Err(&texts::UNSUPPORTED_TYPE));
        assert_eq!(check(&gif(2, 2041)), Err(&texts::IMAGE_TOO_LARGE));
    }

    #[test]
    fn makes_smaller_copies_of_all_types() {
        for (format, _) in ALL {
            let copy = decoded(&scaled(&image(400, 200, format), 128).unwrap());
            assert_eq!(copy.dimensions(), (128, 64), "{format:?}");
            assert!(is_like(copy.get_pixel(10, 32), [255, 0, 0]), "{format:?}");
            assert!(is_like(copy.get_pixel(118, 32), [0, 255, 0]), "{format:?}");
            // Never larger than the image, and always something to see.
            let copy = decoded(&scaled(&image(40, 20, format), 128).unwrap());
            assert_eq!(copy.dimensions(), (40, 20));
            let copy = decoded(&scaled(&image(1000, 1, format), 128).unwrap());
            assert_eq!(copy.dimensions(), (128, 1));
        }
    }

    #[test]
    fn transparent_parts_become_white() {
        let image = RgbaImage::from_fn(200, 200, |x, _| {
            Rgba([255, 0, 0, if x < 100 { 0 } else { 255 }])
        });
        let copy = decoded(&scaled(&encoded(&image.into(), ImageFormat::Png), 128).unwrap());
        assert!(is_like(copy.get_pixel(20, 64), [255, 255, 255]));
        assert!(is_like(copy.get_pixel(108, 64), [255, 0, 0]));
    }

    #[test]
    fn copies_are_the_right_way_up() {
        let jpeg = image(200, 100, ImageFormat::Jpeg);
        // Turned to the right by the camera.
        let exif = b"\xFF\xE1\x00\x22Exif\0\0II\x2A\0\x08\0\0\0\x01\0\x12\x01\x03\0\x01\0\0\0\x06\0\0\0\0\0\0\0";
        let turned = [&jpeg[..2], exif, &jpeg[2..]].concat();
        assert_eq!(check(&turned), Ok("image/jpeg"));
        let copy = decoded(&scaled(&turned, 128).unwrap());
        assert_eq!(copy.dimensions(), (64, 128));
        assert!(is_like(copy.get_pixel(32, 10), [255, 0, 0]));
    }

    #[test]
    fn damaged_images_have_no_copy() {
        for (format, _) in ALL {
            let content = image(64, 64, format);
            for end in 0..content.len().min(64) {
                scaled(&content[..end], 128);
                let _ = check(&content[..end]);
            }
            for position in 0..content.len().min(400) {
                let mut damaged = content.clone();
                damaged[position] ^= 0xFF;
                if check(&damaged).is_ok() {
                    scaled(&damaged, 128);
                }
            }
        }
        let png = image(64, 64, ImageFormat::Png);
        assert_eq!(scaled(&png[..60], 128), None);
        assert_eq!(scaled(b"text", 128), None);
        assert_eq!(scaled(&image(2049, 1, ImageFormat::Png), 128), None);
    }
}
