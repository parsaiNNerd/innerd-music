use std::io::Cursor;

use super::*;

fn read(bytes: &[u8]) -> Option<Lyrics> {
    parse(&mut Cursor::new(bytes))
}

fn texts(lyrics: &Lyrics) -> Vec<&str> {
    lyrics.lines.iter().map(|l| l.text.as_str()).collect()
}

fn times(lyrics: &Lyrics) -> Vec<i64> {
    lyrics.lines.iter().map(|l| l.time_ms).collect()
}

fn syncsafe(n: usize) -> [u8; 4] {
    [21, 14, 7, 0].map(|shift| ((n >> shift) & 0x7F) as u8)
}

fn id3(version: u8, frames: &[(&str, Vec<u8>)]) -> Vec<u8> {
    let mut body = Vec::new();
    for (id, data) in frames {
        body.extend_from_slice(id.as_bytes());
        if version == 4 {
            body.extend(syncsafe(data.len()));
        } else {
            body.extend((data.len() as u32).to_be_bytes());
        }
        body.extend([0, 0]);
        body.extend(data);
    }
    let mut tag = vec![b'I', b'D', b'3', version, 0, 0];
    tag.extend(syncsafe(body.len()));
    tag.extend(body);
    tag
}

fn utf16(text: &str) -> Vec<u8> {
    let mut out = vec![0xFF, 0xFE];
    out.extend(text.encode_utf16().flat_map(u16::to_le_bytes));
    out
}

/// USLT in UTF-8.
fn uslt(text: &str) -> Vec<u8> {
    [&b"\x03eng\0"[..], text.as_bytes()].concat()
}

fn sylt(format: u8, entries: &[(&str, u32)]) -> Vec<u8> {
    let mut data = vec![3, b'e', b'n', b'g', format, 1, 0];
    for (text, time) in entries {
        data.extend(text.as_bytes());
        data.push(0);
        data.extend(time.to_be_bytes());
    }
    data
}

fn vorbis_block(entries: &[&str]) -> Vec<u8> {
    let mut block = 3u32.to_le_bytes().to_vec();
    block.extend(b"abc");
    block.extend((entries.len() as u32).to_le_bytes());
    for entry in entries {
        block.extend((entry.len() as u32).to_le_bytes());
        block.extend(entry.as_bytes());
    }
    block
}

fn flac(entries: &[&str]) -> Vec<u8> {
    let block = vorbis_block(entries);
    let mut file = b"fLaC".to_vec();
    // An empty stream info block, then the last block: the comments.
    file.extend([0, 0, 0, 2, 9, 9, 0x84]);
    file.extend(&(block.len() as u32).to_be_bytes()[1..]);
    file.extend(block);
    file
}

fn page(serial: u32, packet: &[u8]) -> Vec<u8> {
    let mut page = b"OggS\0\0".to_vec();
    page.extend([0; 8]);
    page.extend(serial.to_le_bytes());
    page.extend([0; 8]);
    let mut table = vec![255; packet.len() / 255];
    table.push((packet.len() % 255) as u8);
    page.push(table.len() as u8);
    page.extend(table);
    page.extend(packet);
    page
}

fn atom(kind: &[u8], body: &[u8]) -> Vec<u8> {
    let mut atom = ((body.len() + 8) as u32).to_be_bytes().to_vec();
    atom.extend(kind);
    atom.extend(body);
    atom
}

fn mp4(item: &[u8]) -> Vec<u8> {
    let ilst = atom(b"ilst", item);
    let meta = atom(b"meta", &[&[0; 4][..], &ilst].concat());
    let moov = atom(b"moov", &atom(b"udta", &meta));
    [atom(b"ftyp", b"M4A "), atom(b"mdat", &[7; 40]), moov].concat()
}

fn data_atom(text: &str) -> Vec<u8> {
    atom(
        b"data",
        &[&[0, 0, 0, 1, 0, 0, 0, 0][..], text.as_bytes()].concat(),
    )
}

fn ape(key: &str, value: &str) -> Vec<u8> {
    let mut item = (value.len() as u32).to_le_bytes().to_vec();
    item.extend([0; 4]);
    item.extend(key.as_bytes());
    item.push(0);
    item.extend(value.as_bytes());
    let mut file = vec![1; 50];
    let size = (item.len() + 32) as u32;
    file.extend(item);
    file.extend(b"APETAGEX");
    for n in [2000, size, 1, 0, 0, 0] {
        file.extend(n.to_le_bytes());
    }
    file
}

#[test]
fn reads_plain_lyrics_and_tidies_blank_lines() {
    let lyrics = read(&id3(
        3,
        &[("USLT", uslt("\r\n  one \r\n\r\n\r\ntwo\rthree\n\n"))],
    ))
    .unwrap();
    assert!(!lyrics.synced);
    assert_eq!(texts(&lyrics), ["one", "", "two", "three"]);
}

#[test]
fn reads_lrc_timestamps() {
    let lrc = "[ar:someone]\n[offset:+500]\n[00:10.50]second\n[00:01.5][00:20]<00:01.60>both\n[00:30.000]\n";
    let lyrics = read(&id3(4, &[("USLT", uslt(lrc))])).unwrap();
    assert!(lyrics.synced);
    assert_eq!(texts(&lyrics), ["both", "second", "both"]);
    assert_eq!(times(&lyrics), [1000, 10_000, 19_500]);
}

#[test]
fn keeps_bracketed_words_in_plain_lyrics() {
    let lyrics = text::from_text("[Chorus]\nla la").unwrap();
    assert!(!lyrics.synced);
    assert_eq!(texts(&lyrics), ["[Chorus]", "la la"]);
}

#[test]
fn keeps_persian_intact_and_marks_it_right_to_left() {
    let persian = "می\u{200C}روم به خانه";
    let lyrics = read(&flac(&[&format!("LYRICS={persian}\nHello\n۱۲ سلام")])).unwrap();
    assert_eq!(texts(&lyrics), [persian, "Hello", "۱۲ سلام"]);
    let rtl: Vec<bool> = lyrics.lines.iter().map(|l| l.rtl).collect();
    assert_eq!(rtl, [true, false, true]);
}

#[test]
fn reads_utf16_and_utf8_declared_as_latin1() {
    let mut data = b"\x01per".to_vec();
    data.extend(utf16(""));
    data.extend([0, 0]);
    data.extend(utf16("سلام دنیا"));
    assert_eq!(
        texts(&read(&id3(3, &[("USLT", data)])).unwrap()),
        ["سلام دنیا"]
    );

    let data = [&b"\0per\0"[..], "سلام".as_bytes()].concat();
    assert_eq!(texts(&read(&id3(3, &[("USLT", data)])).unwrap()), ["سلام"]);
}

#[test]
fn prefers_synced_frames_over_plain() {
    let tag = id3(
        4,
        &[
            ("USLT", uslt("plain")),
            ("SYLT", sylt(2, &[("first", 1000), ("second", 2000)])),
        ],
    );
    let lyrics = read(&tag).unwrap();
    assert!(lyrics.synced);
    assert_eq!(times(&lyrics), [1000, 2000]);
}

#[test]
fn joins_word_by_word_sylt_and_shows_frame_timed_as_plain() {
    let words = [("Hel", 10), ("lo", 20), ("\nworld", 30)];
    let lyrics = read(&id3(3, &[("SYLT", sylt(2, &words))])).unwrap();
    assert_eq!(texts(&lyrics), ["Hello", "world"]);
    assert_eq!(times(&lyrics), [10, 30]);

    let lyrics = read(&id3(3, &[("SYLT", sylt(1, &[("a", 1), ("b", 2)]))])).unwrap();
    assert!(!lyrics.synced);
    assert_eq!(texts(&lyrics), ["a", "b"]);
}

#[test]
fn reads_user_text_and_skips_other_frames() {
    let tag = id3(
        3,
        &[
            ("APIC", vec![0; 300]),
            ("TXXX", b"\x03COMMENT\0no".to_vec()),
            ("TXXX", b"\x03Lyrics\0yes".to_vec()),
        ],
    );
    assert_eq!(texts(&read(&tag).unwrap()), ["yes"]);
}

#[test]
fn reads_vorbis_comments_in_flac_and_ogg() {
    let flac = flac(&["TITLE=x", "unsyncedlyrics=in flac"]);
    assert_eq!(texts(&read(&flac).unwrap()), ["in flac"]);

    let long = "word ".repeat(200);
    let entry = format!("LYRICS={long}");
    for (head, tags) in [
        (&b"\x01vorbis"[..], &b"\x03vorbis"[..]),
        (&b"OpusHead"[..], &b"OpusTags"[..]),
    ] {
        let comment = [tags, &vorbis_block(&[&entry])].concat();
        let file = [page(9, b"fishead"), page(5, head), page(5, &comment)].concat();
        assert_eq!(texts(&read(&file).unwrap()), [long.trim()]);
    }
}

#[test]
fn reads_mp4_atoms() {
    let file = mp4(&atom(b"\xa9lyr", &data_atom("in mp4")));
    assert_eq!(texts(&read(&file).unwrap()), ["in mp4"]);

    let name = atom(b"name", b"\0\0\0\0LYRICS");
    let file = mp4(&atom(b"----", &[name, data_atom("freeform")].concat()));
    assert_eq!(texts(&read(&file).unwrap()), ["freeform"]);
}

#[test]
fn reads_ape_tags_and_id3_inside_wav() {
    assert_eq!(texts(&read(&ape("Lyrics", "in ape")).unwrap()), ["in ape"]);

    let tag = id3(3, &[("USLT", uslt("in wav"))]);
    let mut file = b"RIFF\0\0\0\0WAVEdata\x03\0\0\0abc\0id3 ".to_vec();
    file.extend((tag.len() as u32).to_le_bytes());
    file.extend(tag);
    assert_eq!(texts(&read(&file).unwrap()), ["in wav"]);
}

#[test]
fn empty_input_and_files_without_lyrics_give_none() {
    assert_eq!(read(b""), None);
    assert_eq!(read(b"not a song at all, just some bytes"), None);
    assert_eq!(read(&id3(3, &[("TIT2", b"\x03title".to_vec())])), None);
    assert_eq!(read(&id3(3, &[("USLT", uslt("  \n \n"))])), None);
    assert_eq!(read_lyrics(-1), None);
}

#[test]
fn malformed_input_never_panics() {
    let samples = [
        id3(3, &[("USLT", uslt("a\nb")), ("SYLT", sylt(2, &[("x", 1)]))]),
        id3(4, &[("TXXX", b"\x01\xFF\xFEL\0".to_vec())]),
        flac(&["LYRICS=a"]),
        [
            page(1, b"OpusHead"),
            page(
                1,
                &[&b"OpusTags"[..], &vorbis_block(&["LYRICS=a"])].concat(),
            ),
        ]
        .concat(),
        mp4(&atom(b"\xa9lyr", &data_atom("a"))),
        ape("LYRICS", "a"),
    ];
    for sample in samples {
        // Cut off at every length, then with every byte replaced.
        for length in 0..sample.len() {
            read(&sample[..length]);
        }
        for at in 0..sample.len() {
            for value in [0, 1, 0x7F, 0x80, 0xFF] {
                let mut broken = sample.clone();
                broken[at] = value;
                read(&broken);
            }
        }
    }
}

#[cfg(unix)]
#[test]
fn reads_from_a_descriptor_without_closing_it() {
    use std::io::{Read, Seek};
    use std::os::fd::AsRawFd;

    let path = std::env::temp_dir().join(format!("musiccore-lyrics-{}", std::process::id()));
    std::fs::write(&path, flac(&["LYRICS=from disk"])).unwrap();
    let mut file = std::fs::File::open(&path).unwrap();
    assert_eq!(
        texts(&read_lyrics(file.as_raw_fd()).unwrap()),
        ["from disk"]
    );
    let mut again = Vec::new();
    file.rewind().unwrap();
    file.read_to_end(&mut again).unwrap();
    assert!(!again.is_empty());
    std::fs::remove_file(path).unwrap();
}
