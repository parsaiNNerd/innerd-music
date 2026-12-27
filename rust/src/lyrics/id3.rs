//! ID3v2.2 to 2.4: USLT, SYLT and TXXX lyrics frames.

use super::Found;

pub(super) const HEADER: usize = 10;

fn syncsafe(b: &[u8]) -> usize {
    b.iter().fold(0, |n, &x| (n << 7) | usize::from(x & 0x7F))
}

fn big_endian(b: &[u8]) -> usize {
    b.iter().fold(0, |n, &x| (n << 8) | usize::from(x))
}

/// Length of the tag after its 10-byte header, if `header` starts one.
pub(super) fn body_length(header: &[u8]) -> Option<usize> {
    let h = header.get(..HEADER)?;
    (h.starts_with(b"ID3") && (2..=4).contains(&h[3])).then(|| syncsafe(&h[6..10]))
}

/// Undoes unsynchronisation: every FF 00 was FF.
fn resynchronise(data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len());
    let mut after_ff = false;
    for &b in data {
        if !(after_ff && b == 0) {
            out.push(b);
        }
        after_ff = b == 0xFF;
    }
    out
}

/// The lyrics in one tag, given from its "ID3" header on. A cut-off tag gives
/// what is complete.
pub(super) fn read(tag: &[u8]) -> Vec<Found> {
    let mut found = Vec::new();
    let Some(length) = body_length(tag) else {
        return found;
    };
    let version = tag[3];
    let flags = tag[5];
    let body = &tag[HEADER..tag.len().min(HEADER.saturating_add(length))];
    let owned;
    let mut body = if flags & 0x80 != 0 && version < 4 {
        owned = resynchronise(body);
        &owned[..]
    } else {
        body
    };
    // Extended header.
    if version > 2 && flags & 0x40 != 0 {
        let Some(size) = body.get(..4) else {
            return found;
        };
        let skip = if version == 3 {
            big_endian(size).saturating_add(4)
        } else {
            syncsafe(size)
        };
        body = body.get(skip..).unwrap_or_default();
    }

    let (id_length, header_length) = if version == 2 { (3, 6) } else { (4, 10) };
    while body.len() >= header_length && body[0] != 0 {
        let id = &body[..id_length];
        let size_bytes = &body[id_length..id_length * 2];
        // Some writers put a plain number in 2.4 tags.
        let size = if version == 4 && size_bytes.iter().all(|&b| b < 0x80) {
            syncsafe(size_bytes)
        } else {
            big_endian(size_bytes)
        };
        let format = if version == 2 { 0 } else { body[9] };
        let Some(data) = body[header_length..].get(..size) else {
            break;
        };
        body = &body[header_length + size..];
        if !matches!(id, b"USLT" | b"ULT" | b"SYLT" | b"SLT" | b"TXXX" | b"TXX") {
            continue;
        }

        // Compressed and encrypted frames are left alone.
        let (skip, unsynchronised) = match version {
            3 if format & 0xC0 != 0 => continue,
            3 => (usize::from(format & 0x20 != 0), false),
            4 if format & 0x0C != 0 => continue,
            4 => (
                usize::from(format & 0x40 != 0) + 4 * usize::from(format & 0x01 != 0),
                format & 0x02 != 0 || flags & 0x80 != 0,
            ),
            _ => (0, false),
        };
        let Some(data) = data.get(skip..) else {
            continue;
        };
        let owned;
        let data = if unsynchronised {
            owned = resynchronise(data);
            &owned[..]
        } else {
            data
        };
        let frame = match id {
            b"USLT" | b"ULT" => unsynced(data),
            b"SYLT" | b"SLT" => synced(data),
            _ => user_text(data),
        };
        found.extend(frame);
    }
    found
}

/// Splits at the terminator of the encoding (two zero bytes for UTF-16).
fn terminated(encoding: u8, data: &[u8]) -> (&[u8], &[u8]) {
    if encoding == 1 || encoding == 2 {
        let end = data.as_chunks::<2>().0.iter().position(|c| *c == [0, 0]);
        match end {
            Some(i) => (&data[..i * 2], &data[i * 2 + 2..]),
            None => (data, &[]),
        }
    } else {
        match data.iter().position(|&b| b == 0) {
            Some(i) => (&data[..i], &data[i + 1..]),
            None => (data, &[]),
        }
    }
}

/// `little` carries the byte order to UTF-16 strings without their own mark.
fn decode(encoding: u8, data: &[u8], little: &mut bool) -> String {
    match encoding {
        1 | 2 => {
            let data = match data {
                [0xFF, 0xFE, rest @ ..] => {
                    *little = true;
                    rest
                }
                [0xFE, 0xFF, rest @ ..] => {
                    *little = false;
                    rest
                }
                _ => data,
            };
            let little = *little && encoding == 1;
            let units = data.as_chunks::<2>().0.iter().map(|&pair| {
                if little {
                    u16::from_le_bytes(pair)
                } else {
                    u16::from_be_bytes(pair)
                }
            });
            char::decode_utf16(units)
                .map(|c| c.unwrap_or('\u{FFFD}'))
                .collect()
        }
        3 => String::from_utf8_lossy(data).into_owned(),
        // Declared Latin-1, but often really UTF-8 (Persian tags especially).
        _ => match std::str::from_utf8(data) {
            Ok(text) => text.to_owned(),
            Err(_) => data.iter().map(|&b| char::from(b)).collect(),
        },
    }
}

/// Encoding, language, description, text.
fn unsynced(data: &[u8]) -> Option<Found> {
    let (&encoding, rest) = data.split_first()?;
    let (_, rest) = terminated(encoding, rest.get(3..)?);
    let mut little = true;
    let (text, _) = terminated(encoding, rest);
    Some(Found::Text(decode(encoding, text, &mut little)))
}

/// A user text frame whose description says it holds lyrics.
fn user_text(data: &[u8]) -> Option<Found> {
    let (&encoding, rest) = data.split_first()?;
    let (description, value) = terminated(encoding, rest);
    let mut little = true;
    let description = decode(encoding, description, &mut little).to_ascii_uppercase();
    if !super::containers::is_lyrics_key(&description) {
        return None;
    }
    let (value, _) = terminated(encoding, value);
    Some(Found::Text(decode(encoding, value, &mut little)))
}

/// Encoding, language, time format, content type, description, then pairs of
/// text and time.
fn synced(data: &[u8]) -> Option<Found> {
    let (&encoding, rest) = data.split_first()?;
    let time_format = *rest.get(3)?;
    let (_, mut rest) = terminated(encoding, rest.get(5..)?);
    let mut entries: Vec<(i64, String)> = Vec::new();
    let mut little = true;
    while !rest.is_empty() {
        let (text, after) = terminated(encoding, rest);
        let Some(time) = after.get(..4) else {
            break;
        };
        entries.push((big_endian(time) as i64, decode(encoding, text, &mut little)));
        rest = &after[4..];
    }

    // Word-by-word tags mark new lines with a line break; join the words.
    let starts_line = |s: &str| s.starts_with(['\n', '\r']);
    if entries.iter().skip(1).any(|e| starts_line(&e.1)) {
        let mut lines: Vec<(i64, String)> = Vec::new();
        for (time, text) in entries {
            match lines.last_mut() {
                Some(last) if !starts_line(&text) => last.1.push_str(&text),
                _ => lines.push((time, text)),
            }
        }
        entries = lines;
    }

    // Format 2 is milliseconds. MPEG frame numbers cannot be timed, so those
    // lyrics are shown as plain text.
    Some(if time_format == 2 {
        Found::Timed(entries)
    } else {
        let lines: Vec<&str> = entries.iter().map(|e| e.1.trim()).collect();
        Found::Text(lines.join("\n"))
    })
}
