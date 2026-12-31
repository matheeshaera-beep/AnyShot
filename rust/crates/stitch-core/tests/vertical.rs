use stitch_core::{CropInsets, PushStatus, RgbImage, StitchSession};

fn viewport(start: usize) -> RgbImage {
    let mut pixels = Vec::new();
    for y in start..start + 640 {
        for x in 0..320 {
            let seed = ((y * 320 + x) as u32).wrapping_mul(0x9E3779B9);
            pixels.extend_from_slice(&(seed ^ seed.rotate_left(9)).to_le_bytes()[..3]);
        }
    }
    RgbImage::new(320, 640, pixels)
}

#[test]
fn extend_both_sides_and_retrace_without_duplicates() {
    let mut session = StitchSession::new(CropInsets::default());
    assert_eq!(
        session.push_rgb(viewport(240)).status,
        PushStatus::FirstFrame
    );
    assert_eq!(
        session.push_rgb(viewport(240)).status,
        PushStatus::Unchanged
    );
    assert_eq!(session.push_rgb(viewport(0)).status, PushStatus::Appended);
    assert_eq!(
        session.push_rgb(viewport(240)).status,
        PushStatus::ScrolledBack
    );
    let end = session.push_rgb(viewport(480));
    assert_eq!((end.total_width, end.total_height), (320, 1120));
    let path = std::env::temp_dir().join(format!("anyshot-{}.png", std::process::id()));
    let result = session.finish(&path, None).unwrap();
    std::fs::remove_file(path).unwrap();
    assert_eq!((result.width, result.height), (320, 1120));
}

#[test]
fn rejects_invalid_buffer_and_dimension_change() {
    let mut session = StitchSession::new(CropInsets::default());
    assert_eq!(
        session.push_rgba(&[0; 4], 320, 640, 1280).status,
        PushStatus::InvalidFrame
    );
    session.push_rgb(viewport(0));
    let different = RgbImage::new(320, 320, vec![0; 320 * 320 * 3]);
    assert_eq!(session.push_rgb(different).status, PushStatus::InvalidFrame);
}

#[test]
fn disk_capture_retraces_and_crops_beyond_old_limits() {
    let base = std::env::temp_dir().join(format!("anyshot-spool-{}", std::process::id()));
    let file = std::fs::File::create_new(&base).unwrap();
    std::fs::remove_file(&base).unwrap();
    let probe = file.try_clone().unwrap();
    let mut session = StitchSession::vertical_on_disk(file);
    for i in (0..=10).rev().chain(1..=135).chain((20..135).rev()) {
        let report = session.push_rgb(viewport(i * 240));
        assert!(
            matches!(
                report.status,
                PushStatus::FirstFrame | PushStatus::Appended | PushStatus::ScrolledBack
            ),
            "{i}: {report:?}"
        );
    }
    let path = base.with_extension("png");
    let result = session.finish(&path, None).unwrap();
    assert_eq!((result.width, result.height), (320, 33040));
    let bytes = probe.metadata().unwrap().len();
    println!("scratch bytes: {bytes}");
    assert!(bytes < 136 * 320 * 640 * 3 / 2);
    let crop = base.with_extension("crop.png");
    stitch_core::crop_draft(&path, &crop, 120, 32920).unwrap();
    for (name, start, end) in [(path, 0, 33040), (crop, 120, 32920)] {
        let mut decoder =
            png::Decoder::new(std::io::BufReader::new(std::fs::File::open(&name).unwrap()))
                .read_info()
                .unwrap();
        for y in (start..end).step_by(640) {
            let expected = viewport(y);
            for row in expected.data.chunks_exact(960).take(end - y) {
                assert_eq!(
                    decoder.next_row().unwrap().unwrap().data(),
                    row,
                    "row at {y}"
                );
            }
        }
        assert!(decoder.next_row().unwrap().is_none());
        std::fs::remove_file(name).unwrap();
    }
}

#[test]
fn disk_capture_preserves_short_turns_and_fixed_bars() {
    let base = std::env::temp_dir().join(format!("anyshot-turns-{}", std::process::id()));
    let file = std::fs::File::create_new(&base).unwrap();
    std::fs::remove_file(&base).unwrap();
    let mut session = StitchSession::vertical_on_disk(file);
    let stride = 320 * 3;
    for y in [160, 80, 0, 80, 160, 240, 320, 400, 480, 400, 320, 240] {
        let mut frame = viewport(y);
        frame.data[..64 * stride].fill(32);
        frame.data[576 * stride..].fill(200);
        let report = session.push_rgb(frame);
        assert!(
            !matches!(
                report.status,
                PushStatus::GapDetected | PushStatus::InvalidFrame
            ),
            "{y}: {report:?}"
        );
    }
    let path = base.with_extension("png");
    let result = session.finish(&path, None).unwrap();
    assert_eq!(result.height, 1120);
    let mut reader =
        png::Decoder::new(std::io::BufReader::new(std::fs::File::open(&path).unwrap()))
            .read_info()
            .unwrap();
    let mut actual = vec![0; result.height * stride];
    reader.next_frame(&mut actual).unwrap();
    let mut expected = viewport(0).data;
    expected.extend_from_slice(&viewport(480).data[160 * stride..]);
    expected[..64 * stride].fill(32);
    expected[1056 * stride..].fill(200);
    std::fs::remove_file(path).unwrap();
    assert_eq!(
        actual
            .chunks_exact(stride)
            .zip(expected.chunks_exact(stride))
            .position(|(a, b)| a != b),
        None
    );
}

// Repeating feed cards with a different narrow label on each card.
fn cards(start: usize) -> RgbImage {
    let mut data = vec![245u8; 320 * 640 * 3];
    for y in 0..640 {
        let row = y + start;
        for x in 0..320 {
            let ink = if y < 48 || y >= 592 {
                40
            } else if x > 18 && x < 65 && row % 80 < 48 {
                100
            } else if (80..290).contains(&x) && matches!(row % 80, 8..=16 | 26..=34) {
                20
            } else if (80..180).contains(&x) && (42..52).contains(&(row % 80)) {
                ((row / 80 * 53 + x * 19) % 220) as u8
            } else {
                245
            };
            let i = (y * 320 + x) * 3;
            data[i..i + 3].fill(ink);
        }
    }
    RgbImage::new(320, 640, data)
}

#[test]
fn repeated_cards_keep_distinct_labels_across_scroll_speeds() {
    let base = std::env::temp_dir().join(format!("anyshot-cards-{}", std::process::id()));
    let file = std::fs::File::create_new(&base).unwrap();
    std::fs::remove_file(&base).unwrap();
    let mut session = StitchSession::vertical_on_disk(file);
    for start in [0, 13, 186, 349, 580, 660, 900] {
        let report = session.push_rgb(cards(start));
        assert_eq!(report.total_height, 640 + start, "at {start}: {report:?}");
    }
    let path = base.with_extension("png");
    let result = session.finish(&path, None).unwrap();
    let mut reader =
        png::Decoder::new(std::io::BufReader::new(std::fs::File::open(&path).unwrap()))
            .read_info()
            .unwrap();
    std::fs::remove_file(path).unwrap();
    let stride = 320 * 3;
    let mut expected = cards(0).data;
    for (start, count) in [(0, 400), (400, 400), (800, 100)] {
        let frame = cards(start + count);
        expected.truncate(expected.len() - 48 * stride);
        expected.extend_from_slice(&frame.data[(592 - count) * stride..]);
    }
    assert_eq!(result.height, 1540);
    for (y, row) in expected.chunks_exact(stride).enumerate() {
        assert!(
            reader.next_row().unwrap().unwrap().data() == row,
            "incorrect row {y}"
        );
    }
}

#[test]
fn short_scroll_keeps_footer_only_once() {
    let base = std::env::temp_dir().join(format!("anyshot-short-{}", std::process::id()));
    let file = std::fs::File::create_new(&base).unwrap();
    std::fs::remove_file(&base).unwrap();
    let mut session = StitchSession::vertical_on_disk(file);
    let frame = |y| {
        let mut image = viewport(y);
        image.data[580 * 960..].fill(30);
        image
    };
    session.push_rgb(frame(0));
    session.push_rgb(frame(37));
    let path = base.with_extension("png");
    let result = session.finish(&path, None).unwrap();
    let mut reader =
        png::Decoder::new(std::io::BufReader::new(std::fs::File::open(&path).unwrap()))
            .read_info()
            .unwrap();
    std::fs::remove_file(path).unwrap();
    assert_eq!(result.height, 677);
    let mut expected = frame(0).data;
    expected.truncate(580 * 960);
    expected.extend_from_slice(&frame(37).data[543 * 960..]);
    for (y, row) in expected.chunks_exact(960).enumerate() {
        assert!(
            reader.next_row().unwrap().unwrap().data() == row,
            "incorrect row {y}"
        );
    }
}
