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

/// The type of an image that can be stored, and its content without what the camera added, e.g. where the
/// photo was made. Only how the image has to be turned is kept. Does not read the image itself.
pub(crate) fn check(content: &[u8]) -> Result<(&'static str, Vec<u8>), &'static Text> {
    let unsupported = &texts::UNSUPPORTED_TYPE;
    let format = format(content).ok_or(unsupported)?;
    let mut kept = Vec::with_capacity(content.len());
    let (size, orientation) = match format {
        ImageFormat::Gif => (gif(content, &mut kept), Orientation::NoTransforms),
        // A damaged header must not end the request in another way.
        _ => catch_unwind(|| {
            let reader = ImageReader::with_format(Cursor::new(content), format);
            let mut decoder = reader.into_decoder().ok()?;
            let orientation = decoder.orientation().unwrap_or(Orientation::NoTransforms);
            Some((Some(decoder.dimensions()), orientation))
        })
        .ok()
        .flatten()
        .ok_or(unsupported)?,
    };
    let (width, height) = size.ok_or(unsupported)?;
    if width.max(height) > MAX_IMAGE_SIZE {
        return Err(&texts::IMAGE_TOO_LARGE);
    }
    if width == 0 || height == 0 {
        return Err(unsupported);
    }
    match format {
        ImageFormat::Jpeg => jpeg(content, orientation, &mut kept),
        ImageFormat::Png => png(content, orientation, &mut kept),
        ImageFormat::WebP => webp(content, orientation, &mut kept),
        _ => Some(()),
    }
    .ok_or(unsupported)?;
    Ok((format.to_mime_type(), kept))
}

/// The only information of the camera that is kept, `None` if the image does not have to be turned.
fn exif(orientation: Orientation) -> Option<[u8; 26]> {
    let mut exif = *b"II\x2A\0\x08\0\0\0\x01\0\x12\x01\x03\0\x01\0\0\0\x01\0\0\0\0\0\0\0";
    exif[18] = orientation.to_exif();
    (orientation != Orientation::NoTransforms).then_some(exif)
}

/// Reads the parts of a file one after another, `None` at its end.
struct Parts<'a>(&'a [u8]);

impl<'a> Parts<'a> {
    /// Everything since the rest was this one.
    fn since(&self, start: &'a [u8]) -> &'a [u8] {
        &start[..start.len() - self.0.len()]
    }

    /// Up to the end if the file has less.
    fn take(&mut self, count: usize) -> &'a [u8] {
        let (taken, rest) = self.0.split_at(count.min(self.0.len()));
        self.0 = rest;
        taken
    }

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

/// Returns a size that is large enough for the image and for each of its frames, which can be larger. `None`
/// if it is damaged or has too many frames. Does not keep comments and data of programs.
fn gif(content: &[u8], kept: &mut Vec<u8>) -> Option<(u32, u32)> {
    let mut parts = Parts(content.get(6..)?);
    let (mut width, mut height) = (parts.number()?, parts.number()?);
    let flags = parts.byte()?;
    parts.skip(2)?;
    parts.gif_colors(flags)?;
    kept.extend(parts.since(content));
    let mut frames = 0;
    loop {
        let start = parts.0;
        match parts.byte() {
            // The end is sometimes missing.
            None | Some(0x3B) => {
                kept.push(0x3B);
                return (frames > 0).then_some((width, height));
            }
            Some(0x21) => {
                let kind = parts.byte()?;
                // How often it is repeated.
                let is_loop = parts.0.starts_with(b"\x0BNETSCAPE2.0")
                    || parts.0.starts_with(b"\x0BANIMEXTS1.0");
                parts.gif_blocks()?;
                if kind == 0xF9 || kind == 0xFF && is_loop {
                    kept.extend(parts.since(start));
                }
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
                kept.extend(parts.since(start));
            }
            Some(_) => return None,
        }
    }
}

/// `None` if it is damaged or has too many scans. Ends with the image, because some cameras add more after
/// it, e.g. a video.
fn jpeg(content: &[u8], orientation: Orientation, kept: &mut Vec<u8>) -> Option<()> {
    kept.extend([0xFF, 0xD8]);
    if let Some(exif) = exif(orientation) {
        let length = 2 + 6 + exif.len() as u16;
        kept.extend([0xFF, 0xE1]);
        kept.extend(length.to_be_bytes());
        kept.extend(b"Exif\0\0");
        kept.extend(exif);
    }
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
        let start = parts.0;
        match current {
            0xD9 => {
                kept.extend([0xFF, 0xD9]);
                return Some(());
            }
            // These have no content.
            0x01 | 0xD0..=0xD7 => {
                kept.extend([0xFF, current]);
                continue;
            }
            _ => {}
        }
        let length = usize::from(u16::from_be_bytes([parts.byte()?, parts.byte()?]));
        let data = parts.0;
        parts.skip(length.checked_sub(2)?)?;
        let is_kept = match current {
            // Only what is needed to show the right colors.
            0xE0 => data.starts_with(b"JFIF\0"),
            0xE2 => data.starts_with(b"ICC_PROFILE\0"),
            0xEE => data.starts_with(b"Adobe"),
            0xE1..=0xEF | 0xFE => false,
            _ => true,
        };
        if is_kept {
            kept.extend([0xFF, current]);
            kept.extend(parts.since(start));
        }
        if current != 0xDA {
            continue;
        }
        scans += 1;
        if scans > MAX_JPEG_SCANS {
            return None;
        }
        let image = parts.0;
        while next.is_none() {
            let before = parts.since(image);
            if parts.byte()? == 0xFF {
                // Others are part of the image.
                next = marker(&mut parts).filter(|marker| !matches!(marker, 0 | 0xD0..=0xD7));
                if next.is_some() {
                    kept.extend(before);
                }
            }
        }
    }
}

/// A damaged file is kept up to where it is damaged. `None` if not even the start is there.
fn png(content: &[u8], orientation: Orientation, kept: &mut Vec<u8>) -> Option<()> {
    const START: usize = 8;
    /// The image, its colors and its frames.
    const KEPT: [&[u8; 4]; 15] = [
        b"IHDR", b"PLTE", b"IDAT", b"IEND", b"tRNS", b"cHRM", b"gAMA", b"iCCP", b"sRGB", b"sBIT",
        b"cICP", b"pHYs", b"acTL", b"fcTL", b"fdAT",
    ];
    kept.extend(content.get(..START)?);
    let mut parts = Parts(&content[START..]);
    while let Some((length, rest)) = parts.0.split_first_chunk() {
        let start = parts.0;
        // It ends within the start of a part.
        let Some(kind) = rest.first_chunk() else {
            break;
        };
        let length = u32::from_be_bytes(*length) as usize;
        parts.take(length.saturating_add(12));
        if KEPT.contains(&kind) {
            kept.extend(parts.since(start));
        }
        if kind == b"IHDR"
            && let Some(exif) = exif(orientation)
        {
            let chunk = [&b"eXIf"[..], &exif].concat();
            kept.extend((exif.len() as u32).to_be_bytes());
            kept.extend(&chunk);
            kept.extend(crc32fast::hash(&chunk).to_be_bytes());
        }
        if kind == b"IEND" {
            break;
        }
    }
    Some(())
}

fn webp(content: &[u8], orientation: Orientation, kept: &mut Vec<u8>) -> Option<()> {
    const START: usize = 12;
    const EXIF: u8 = 0x08;
    const XMP: u8 = 0x04;
    /// The image, its colors and its frames.
    const KEPT: [&[u8; 4]; 7] = [
        b"VP8X", b"VP8 ", b"VP8L", b"ALPH", b"ANIM", b"ANMF", b"ICCP",
    ];
    kept.extend(content.get(..START)?);
    let length = u32::from_le_bytes(*content[4..].first_chunk()?) as usize;
    let end = length.saturating_add(8).min(content.len());
    let mut parts = Parts(content.get(START..end)?);
    let exif = exif(orientation);
    let mut has_flags = false;
    while let Some((kind, rest)) = parts.0.split_first_chunk() {
        let start = parts.0;
        // It ends within the start of a part.
        let Some(length) = rest.first_chunk() else {
            break;
        };
        let length = u32::from_le_bytes(*length) as usize;
        parts.take(length.checked_next_multiple_of(2)?.saturating_add(8));
        if !KEPT.contains(&kind) {
            continue;
        }
        let flags = kept.len() + 8;
        kept.extend(parts.since(start));
        if kind == b"VP8X"
            && let Some(flags) = kept.get_mut(flags)
        {
            has_flags = true;
            *flags &= !(EXIF | XMP);
            if exif.is_some() {
                *flags |= EXIF;
            }
        }
    }
    // Without the flags, there was nothing that tells how to turn it.
    if let Some(exif) = exif.filter(|_| has_flags) {
        if !kept.len().is_multiple_of(2) {
            kept.push(0);
        }
        kept.extend(b"EXIF");
        kept.extend((exif.len() as u32).to_le_bytes());
        kept.extend(exif);
    }
    let length = u32::try_from(kept.len() - 8).ok()?;
    kept[4..8].copy_from_slice(&length.to_le_bytes());
    Some(())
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
    // The limits only count what is needed in addition.
    if decoder.total_bytes() > MAX_DECODED {
        return None;
    }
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
    /// Already without anything that is not kept.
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

    fn check(content: &[u8]) -> Result<&'static str, &'static Text> {
        super::check(content).map(|(content_type, _)| content_type)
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
        let turned = with_camera_data(&jpeg, ImageFormat::Jpeg);
        assert_eq!(check(&turned), Ok("image/jpeg"));
        let copy = decoded(&scaled(&turned, 128).unwrap());
        assert_eq!(copy.dimensions(), (64, 128));
        assert!(is_like(copy.get_pixel(32, 10), [255, 0, 0]));
    }

    /// The camera was turned to the right, and tells where it was.
    pub(crate) fn with_camera_data(content: &[u8], format: ImageFormat) -> Vec<u8> {
        let mut exif =
            b"II\x2A\0\x08\0\0\0\x01\0\x12\x01\x03\0\x01\0\0\0\x06\0\0\0\0\0\0\0".to_vec();
        exif.extend(SECRET);
        if exif.len() % 2 == 1 {
            exif.push(0);
        }
        let length = exif.len() as u32;
        match format {
            ImageFormat::Jpeg => {
                let part = |marker: u8, data: &[u8]| {
                    let length = (data.len() as u16 + 2).to_be_bytes();
                    [&[0xFF, marker], &length[..], data].concat()
                };
                let start = [
                    part(0xE1, &[b"Exif\0\0", &exif[..]].concat()),
                    part(0xE1, &[b"http://ns.adobe.com/xap/1.0/\0", SECRET].concat()),
                    part(0xE2, &[b"MPF\0", SECRET].concat()),
                    part(0xFE, SECRET),
                ];
                [&content[..2], &start.concat(), &content[2..], SECRET].concat()
            }
            ImageFormat::Png => {
                let chunk = |kind: &[u8; 4], data: &[u8]| {
                    let chunk = [&kind[..], data].concat();
                    let length = (data.len() as u32).to_be_bytes();
                    [&length[..], &chunk, &crc32fast::hash(&chunk).to_be_bytes()].concat()
                };
                let text = chunk(b"tEXt", &[b"Location\0", SECRET].concat());
                let chunks = [chunk(b"eXIf", &exif), text].concat();
                [&content[..33], &chunks, &content[33..], SECRET].concat()
            }
            ImageFormat::WebP => {
                let size = image::load_from_memory(content).unwrap();
                let [width, height] = [size.width() - 1, size.height() - 1].map(u32::to_le_bytes);
                let flags = [0x0C, 0, 0, 0];
                let xmp = [&b"XMP "[..], &(SECRET.len() as u32).to_le_bytes(), SECRET];
                assert_eq!(SECRET.len() % 2, 0);
                let mut new = [
                    &content[..12],
                    b"VP8X\x0A\0\0\0",
                    &flags,
                    &width[..3],
                    &height[..3],
                    &content[12..],
                    b"EXIF",
                    &length.to_le_bytes(),
                    &exif,
                    &xmp.concat(),
                ]
                .concat();
                let length = new.len() as u32 - 8;
                new[4..8].copy_from_slice(&length.to_le_bytes());
                new.extend(SECRET);
                new
            }
            _ => {
                let end = content.len() - 1;
                let block = |kind: &[u8], data: &[u8]| {
                    [b"\x21", kind, &[data.len() as u8], data, b"\0"].concat()
                };
                let program = [
                    &b"\x21\xFF\x0BXMP DataXMP"[..],
                    &[SECRET.len() as u8],
                    SECRET,
                    b"\0",
                ];
                let blocks = [block(b"\xFE", SECRET), program.concat()].concat();
                [&content[..end], &blocks, &content[end..], SECRET].concat()
            }
        }
    }

    pub(crate) const SECRET: &[u8] = b"52.5163 13.3777 at home!";

    pub(crate) fn has_secret(content: &[u8]) -> bool {
        content.windows(SECRET.len()).any(|part| part == SECRET)
    }

    #[test]
    fn keeps_nothing_that_the_camera_added_but_how_to_turn_the_image() {
        for (format, content_type) in ALL {
            let plain = image(200, 100, format);
            let (found, same) = super::check(&plain).unwrap();
            assert!(found == content_type && same == plain, "{format:?}");

            let original = with_camera_data(&plain, format);
            assert!(has_secret(&original));
            let (_, kept) = super::check(&original).unwrap();
            assert!(!has_secret(&kept), "{format:?}");
            // Nothing changes the second time.
            assert!(super::check(&kept).unwrap().1 == kept, "{format:?}");
            let before = image::load_from_memory(&original).unwrap();
            assert!(image::load_from_memory(&kept).unwrap() == before);
            let copy = decoded(&scaled(&kept, 128).unwrap());
            let turned = format != ImageFormat::Gif;
            let size = if turned { (64, 128) } else { (128, 64) };
            assert_eq!(copy.dimensions(), size, "{format:?}");
        }
    }

    #[test]
    fn keeps_colors_and_animations() {
        let jpeg = image(8, 8, ImageFormat::Jpeg);
        let colors = b"\xFF\xE2\0\x10ICC_PROFILE\0\x01\x01\xFF\xEE\0\x0EAdobe\0\x64\0\0\0\0\x01";
        let jpeg = [&jpeg[..2], colors, &jpeg[2..]].concat();
        assert!(super::check(&jpeg).unwrap().1 == jpeg);
        let gif = image(8, 8, ImageFormat::Gif);
        let end = gif.len() - 1;
        let repeated = b"\x21\xFF\x0BNETSCAPE2.0\x03\x01\0\0\0";
        let gif = [&gif[..end], repeated, &gif[end..]].concat();
        assert!(super::check(&gif).unwrap().1 == gif);
    }

    /// The largest one in memory: 16 bits for each of the four colors.
    #[test]
    fn makes_a_copy_of_the_largest_image() {
        let size = MAX_IMAGE_SIZE;
        let image = image::ImageBuffer::from_pixel(size, size, Rgba([u16::MAX, 0, 0, u16::MAX]));
        let content = encoded(&DynamicImage::ImageRgba16(image), ImageFormat::Png);
        assert_eq!(check(&content), Ok("image/png"));
        let copy = decoded(&scaled(&content, 128).unwrap());
        assert!(is_like(copy.get_pixel(64, 64), [255, 0, 0]));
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

    /// The image itself is complete, and browsers show it too.
    #[test]
    fn accepts_images_that_end_within_their_last_part() {
        let png = image(8, 8, ImageFormat::Png);
        for cut in 1..12 {
            let content = &png[..png.len() - cut];
            assert_eq!(check(content), Ok("image/png"), "{cut}");
        }
        let webp = image(8, 8, ImageFormat::WebP);
        for more in 1..12 {
            // The start of another part.
            let content = [&webp[..], &b"XMP \x20\0\0\0abcd"[..more]].concat();
            assert_eq!(check(&content), Ok("image/webp"), "{more}");
        }
    }
}
