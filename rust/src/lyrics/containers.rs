//! Finds the tags: ID3v2 (also inside WAV and AIFF), FLAC and Ogg Vorbis
//! comments, MP4 atoms and APEv2. Every size is checked and limited.

use std::io::{Read, Seek, SeekFrom};

use super::{Found, id3};

/// Largest tag block read into memory. Covers inside tags can be big.
const LIMIT: u64 = 32 * 1024 * 1024;
/// Most chunks, atoms or pages looked at, so a broken file cannot stall.
const STEPS: usize = 20_000;

pub(super) fn is_lyrics_key(key: &str) -> bool {
    matches!(
        key,
        "LYRICS" | "UNSYNCEDLYRICS" | "UNSYNCED LYRICS" | "SYNCEDLYRICS" | "SYNCED LYRICS"
    )
}

/// Up to `length` bytes at `offset`; shorter at the end of the file.
fn read_at<R: Read + Seek>(source: &mut R, offset: u64, length: u64) -> Vec<u8> {
    let mut out = Vec::new();
    if source.seek(SeekFrom::Start(offset)).is_ok() {
        // On a read error, what arrived is still parsed.
        let _ = source.take(length.min(LIMIT)).read_to_end(&mut out);
    }
    out
}

fn u32_be(b: &[u8]) -> u32 {
    b.iter().take(4).fold(0, |n, &x| (n << 8) | u32::from(x))
}

fn u32_le(b: &[u8]) -> u32 {
    b.iter()
        .take(4)
        .rev()
        .fold(0, |n, &x| (n << 8) | u32::from(x))
}

pub(super) fn find<R: Read + Seek>(source: &mut R) -> Vec<Found> {
    let mut found = Vec::new();
    let Ok(end) = source.seek(SeekFrom::End(0)) else {
        return found;
    };

    let mut start = 0;
    if let Some(length) = id3::body_length(&read_at(source, 0, id3::HEADER as u64)) {
        let total = (id3::HEADER + length) as u64;
        found.extend(id3::read(&read_at(source, 0, total)));
        start = total;
    }

    let magic = read_at(source, start, 12);
    match (magic.get(..4), magic.get(4..8), magic.get(8..12)) {
        (Some(b"fLaC"), ..) => found.extend(flac(source, start + 4)),
        (Some(b"OggS"), ..) => found.extend(ogg(source, start)),
        (_, Some(b"ftyp"), _) => mp4(source, start, end, &[], &mut found),
        (Some(b"RIFF"), _, Some(b"WAVE")) => chunks(source, start + 12, end, false, &mut found),
        (Some(b"FORM"), _, Some(b"AIFF" | b"AIFC")) => {
            chunks(source, start + 12, end, true, &mut found)
        }
        _ => {}
    }
    found.extend(ape(source, end));
    found
}

fn chunks<R: Read + Seek>(
    source: &mut R,
    mut at: u64,
    end: u64,
    big: bool,
    found: &mut Vec<Found>,
) {
    for _ in 0..STEPS {
        let header = read_at(source, at, 8);
        if header.len() < 8 {
            break;
        }
        let size = u64::from(if big {
            u32_be(&header[4..])
        } else {
            u32_le(&header[4..])
        });
        if header[..4].eq_ignore_ascii_case(b"id3 ") {
            found.extend(id3::read(&read_at(source, at + 8, size)));
        }
        // Chunks are padded to an even length.
        at += 8 + size + (size & 1);
        if at >= end {
            break;
        }
    }
}

/// `KEY=value` entries of a Vorbis comment block.
fn vorbis(block: &[u8]) -> Vec<Found> {
    let mut found = Vec::new();
    let mut rest = block;
    let mut take = |length: usize| {
        let part = rest.get(..length)?;
        rest = &rest[length..];
        Some(part)
    };
    let mut read = || {
        let vendor = u32_le(take(4)?) as usize;
        take(vendor)?;
        let count = u32_le(take(4)?);
        for _ in 0..count {
            let length = u32_le(take(4)?) as usize;
            let entry = take(length)?;
            let Some(equals) = entry.iter().position(|&b| b == b'=') else {
                continue;
            };
            let key = String::from_utf8_lossy(&entry[..equals]).to_ascii_uppercase();
            if is_lyrics_key(&key) {
                let value = String::from_utf8_lossy(&entry[equals + 1..]).into_owned();
                found.push(Found::Text(value));
            }
        }
        Some(())
    };
    // A cut-off block still gives the entries before the cut.
    let _ = read();
    found
}

fn flac<R: Read + Seek>(source: &mut R, mut at: u64) -> Vec<Found> {
    for _ in 0..STEPS {
        let header = read_at(source, at, 4);
        if header.len() < 4 {
            break;
        }
        let size = u64::from(u32_be(&header[1..]));
        if header[0] & 0x7F == 4 {
            return vorbis(&read_at(source, at + 4, size));
        }
        if header[0] & 0x80 != 0 {
            break;
        }
        at += 4 + size;
    }
    Vec::new()
}

/// The comment packet (the second one) of the first Vorbis or Opus stream.
fn ogg<R: Read + Seek>(source: &mut R, mut at: u64) -> Vec<Found> {
    let mut serial = None;
    let mut packet = Vec::new();
    let mut finished = 0;
    for _ in 0..STEPS {
        let header = read_at(source, at, 27);
        if header.len() < 27 || !header.starts_with(b"OggS") {
            break;
        }
        let table = read_at(source, at + 27, u64::from(header[26]));
        let size: u64 = table.iter().map(|&s| u64::from(s)).sum();
        let body_at = at + 27 + table.len() as u64;
        at = body_at + size;
        let stream = u32_le(&header[14..]);
        if serial.is_none() {
            // Skip other streams, such as a picture track, until audio starts.
            let body = read_at(source, body_at, 8);
            if !body.starts_with(b"\x01vorbis") && !body.starts_with(b"OpusHead") {
                continue;
            }
            serial = Some(stream);
        }
        if serial != Some(stream) {
            continue;
        }
        let body = read_at(source, body_at, size);
        let mut used = 0;
        for &segment in &table {
            let next = (used + usize::from(segment)).min(body.len());
            packet.extend_from_slice(&body[used.min(next)..next]);
            used = next;
            if segment < 255 {
                if finished == 1 {
                    return comment_packet(&packet);
                }
                finished += 1;
                packet.clear();
            }
        }
        if packet.len() as u64 > LIMIT {
            break;
        }
    }
    Vec::new()
}

fn comment_packet(packet: &[u8]) -> Vec<Found> {
    packet
        .strip_prefix(b"\x03vorbis")
        .or_else(|| packet.strip_prefix(b"OpusTags"))
        .map(vorbis)
        .unwrap_or_default()
}

/// Walks to `moov/udta/meta/ilst` and reads `©lyr` and freeform LYRICS atoms.
/// `path` is the chain of atoms entered so far.
fn mp4<R: Read + Seek>(
    source: &mut R,
    mut at: u64,
    end: u64,
    path: &[[u8; 4]],
    found: &mut Vec<Found>,
) {
    for _ in 0..STEPS {
        if at.saturating_add(8) > end {
            break;
        }
        let header = read_at(source, at, 16);
        if header.len() < 8 {
            break;
        }
        let kind = [header[4], header[5], header[6], header[7]];
        let mut skip = 8;
        let size = match u32_be(&header) {
            0 => end - at,
            1 if header.len() == 16 => {
                skip = 16;
                header[8..].iter().fold(0, |n, &x| (n << 8) | u64::from(x))
            }
            n => u64::from(n),
        };
        if size < skip || size > end - at {
            break;
        }
        let body = at + skip;
        let next = at + size;
        let enter = match (path.len(), &kind) {
            (0, b"moov") | (1, b"udta" | b"meta") => true,
            (2, b"meta") => path[1] == *b"udta",
            (2 | 3, b"ilst") => path.last() == Some(b"meta"),
            _ => false,
        };
        if enter {
            // "meta" starts with 4 bytes of version and flags.
            let inner = if kind == *b"meta" { body + 4 } else { body };
            let mut deeper = path.to_vec();
            deeper.push(kind);
            mp4(source, inner, next, &deeper, found);
        } else if path.last() == Some(b"ilst") && matches!(&kind, b"\xa9lyr" | b"----") {
            found.extend(mp4_item(&read_at(source, body, next - body), &kind));
        }
        at = next;
    }
}

fn mp4_item(mut item: &[u8], kind: &[u8; 4]) -> Option<Found> {
    let mut name = None;
    let mut value = None;
    while item.len() >= 8 {
        let size = u32_be(item) as usize;
        let atom = item.get(..size).filter(|a| a.len() >= 8)?;
        match &atom[4..8] {
            b"name" => name = atom.get(12..),
            // Version and type, then locale; type 2 is UTF-16.
            b"data" => value = atom.get(16..).map(|text| (u32_be(&atom[8..]), text)),
            _ => {}
        }
        item = &item[size..];
    }
    if kind == b"----" && !is_lyrics_key(&String::from_utf8_lossy(name?).to_ascii_uppercase()) {
        return None;
    }
    let (format, text) = value?;
    Some(Found::Text(if format == 2 {
        let units = text
            .as_chunks::<2>()
            .0
            .iter()
            .map(|&pair| u16::from_be_bytes(pair));
        char::decode_utf16(units)
            .map(|c| c.unwrap_or('\u{FFFD}'))
            .collect()
    } else {
        String::from_utf8_lossy(text).into_owned()
    }))
}

/// APEv2 at the end of the file, possibly before an ID3v1 tag.
fn ape<R: Read + Seek>(source: &mut R, end: u64) -> Vec<Found> {
    let mut found = Vec::new();
    for trailing in [0, 128] {
        let Some(footer_at) = end.checked_sub(trailing + 32) else {
            continue;
        };
        let footer = read_at(source, footer_at, 32);
        if !footer.starts_with(b"APETAGEX") || footer.len() < 32 {
            continue;
        }
        // The size covers the items and this footer.
        let size = u64::from(u32_le(&footer[12..]));
        let Some(items_at) = (footer_at + 32).checked_sub(size) else {
            break;
        };
        let items = read_at(source, items_at, size.saturating_sub(32));
        let mut rest = &items[..];
        for _ in 0..u32_le(&footer[16..]) {
            let Some(header) = rest.get(..8) else {
                break;
            };
            let length = u32_le(header) as usize;
            rest = &rest[8..];
            let Some(zero) = rest.iter().position(|&b| b == 0) else {
                break;
            };
            let key = String::from_utf8_lossy(&rest[..zero]).to_ascii_uppercase();
            let Some(value) = rest[zero + 1..].get(..length) else {
                break;
            };
            if is_lyrics_key(&key) {
                found.push(Found::Text(String::from_utf8_lossy(value).into_owned()));
            }
            rest = &rest[zero + 1 + length..];
        }
        break;
    }
    found
}
