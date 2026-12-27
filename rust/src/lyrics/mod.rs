//! Lyrics stored inside a song file. One call per song: the Android side opens
//! the file, and this reads only the tag areas, then cleans and times the text.

mod containers;
mod id3;
mod text;

use std::io::{Read, Seek};

pub use text::{LyricLine, Lyrics};

/// What one tag holds.
enum Found {
    /// Already timed by the tag (ID3 SYLT).
    Timed(Vec<(i64, String)>),
    /// Plain or LRC text.
    Text(String),
}

/// Lyrics of the file behind `source`; None when it has none or cannot be read.
/// Timed lyrics win over plain ones when a file has both.
pub fn parse<R: Read + Seek>(source: &mut R) -> Option<Lyrics> {
    let mut plain = None;
    for found in containers::find(source) {
        let lyrics = match found {
            Found::Timed(lines) => text::timed(lines),
            Found::Text(raw) => text::from_text(&raw),
        };
        match lyrics {
            Some(lyrics) if lyrics.synced => return Some(lyrics),
            Some(lyrics) => plain = plain.or(Some(lyrics)),
            None => {}
        }
    }
    plain
}

/// Reads the lyrics from an open file descriptor, which stays owned (and is
/// closed) by the caller.
#[uniffi::export]
pub fn read_lyrics(fd: i32) -> Option<Lyrics> {
    #[cfg(unix)]
    {
        use std::fs::File;
        use std::io::BufReader;
        use std::mem::ManuallyDrop;
        use std::os::fd::FromRawFd;

        if fd < 0 {
            return None;
        }
        // SAFETY: the caller keeps `fd` open during this call, and ManuallyDrop
        // keeps this File from closing it.
        let file = ManuallyDrop::new(unsafe { File::from_raw_fd(fd) });
        parse(&mut BufReader::new(&*file))
    }
    // Only so that the host build that generates the bindings works on Windows.
    #[cfg(not(unix))]
    {
        let _ = fd;
        None
    }
}

#[cfg(test)]
mod tests;
