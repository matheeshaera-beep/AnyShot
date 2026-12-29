use crate::session::Placement;
use std::collections::BTreeMap;
use std::fs::File;
use std::io::{self, BufReader, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::Path;

/// The file is unlinked immediately on Android. Closing it, including on process
/// death, frees its space. Only one offset per distinct keyframe stays in RAM.
pub(crate) struct Spool {
    file: File,
    offsets: BTreeMap<i32, (u64, usize)>,
}

impl Spool {
    pub fn new(file: File) -> Self {
        Self {
            file,
            offsets: BTreeMap::new(),
        }
    }

    pub fn store(&mut self, frame: &Placement, footer: usize) -> io::Result<()> {
        let y = frame.origin.y;
        if self.offsets.contains_key(&y) {
            return Ok(());
        }
        // Earlier keyframes can only get closer as more anchors are inserted.
        // The fixed footer also only shrinks, so no earlier row will be needed.
        let skip = self.offsets.range(..y).next_back().map_or(0, |(&prev, _)| {
            frame
                .image
                .height
                .saturating_sub(footer + (y - prev) as usize)
        });
        let offset = self.file.stream_position()?;
        self.file
            .write_all(&frame.image.data[skip * frame.image.width * 3..])?;
        self.offsets.insert(y, (offset, skip));
        Ok(())
    }

    pub fn export(
        &mut self,
        path: &Path,
        width: usize,
        height: usize,
        footer: usize,
    ) -> io::Result<usize> {
        let first = *self.offsets.first_key_value().unwrap().0;
        let last = *self.offsets.last_key_value().unwrap().0;
        let total = height + (last - first) as usize;
        let stride = (width * 3) as u64;
        let end = height - footer;
        let mut previous = first;
        write_png(path, width, total, |out| {
            for (&y, &(offset, skip)) in &self.offsets {
                // Read only newly exposed rows. Keep the first header and last footer once.
                let start = if y == first {
                    0
                } else {
                    end.checked_sub((y - previous) as usize)
                        .ok_or_else(|| io::Error::other("missing rows"))?
                };
                let stop = if y == last { height } else { end };
                self.file.seek(SeekFrom::Start(
                    offset
                        + start
                            .checked_sub(skip)
                            .ok_or_else(|| io::Error::other("invalid row range"))?
                            as u64
                            * stride,
                ))?;
                let bytes = (stop - start) as u64 * stride;
                if io::copy(&mut Read::by_ref(&mut self.file).take(bytes), out)? != bytes {
                    return Err(io::Error::other("incomplete frame"));
                }
                previous = y;
            }
            Ok(())
        })?;
        Ok(total)
    }
}

fn write_png(
    path: &Path,
    width: usize,
    height: usize,
    rows: impl FnOnce(&mut dyn Write) -> io::Result<()>,
) -> io::Result<()> {
    let mut file = BufWriter::new(File::create(path)?);
    let mut encoder = png::Encoder::new(&mut file, width as u32, height as u32);
    encoder.set_color(png::ColorType::Rgb);
    encoder.set_depth(png::BitDepth::Eight);
    encoder.set_compression(png::Compression::Fast);
    let mut writer = encoder.write_header()?;
    let mut stream = writer.stream_writer()?;
    rows(&mut stream)?;
    stream.finish()?;
    writer.finish()?;
    file.flush()
}

/// Only used with the RGB8 drafts generated above. Decode a row at a time.
pub fn crop_draft(input: &Path, output: &Path, top: usize, bottom: usize) -> io::Result<()> {
    let mut reader = png::Decoder::new(BufReader::new(File::open(input)?))
        .read_info()
        .map_err(io::Error::other)?;
    let info = reader.info();
    if top >= bottom
        || bottom > info.height as usize
        || info.color_type != png::ColorType::Rgb
        || info.bit_depth != png::BitDepth::Eight
    {
        return Err(io::Error::other("invalid crop"));
    }
    write_png(output, info.width as usize, bottom - top, |out| {
        for y in 0..bottom {
            let row = reader
                .next_row()
                .map_err(io::Error::other)?
                .ok_or_else(|| io::Error::other("missing row"))?;
            if y >= top {
                out.write_all(row.data())?;
            }
        }
        Ok(())
    })
}
