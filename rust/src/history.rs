//! Play history: what was played last and how often, in its own small file, so
//! trouble with it never touches the playlists. Songs are matched like playlist entries.

use std::cmp::Reverse;
use std::fs;
use std::io;
use std::path::{Path, PathBuf};

use crate::Song;
use crate::store::{List, Lookup, SavedSong, escape, resolve, save, unescape};

/// The longest either smart list gets.
pub const SHOWN: usize = 100;
/// Songs remembered; beyond this the least played, longest ago, is forgotten.
const KEPT: usize = 1000;
const HEADER: &str = "music-history 1";

#[derive(Clone, Copy, Debug)]
struct Stats {
    count: u32,
    /// Grows with every play, so no clock is needed to know which came last.
    last: u64,
}

#[derive(Default)]
pub struct History {
    path: Option<PathBuf>,
    songs: Vec<SavedSong>,
    stats: Vec<Stats>,
}

impl History {
    pub fn open(path: &Path) -> Self {
        let bytes = match fs::read(path) {
            Ok(bytes) => bytes,
            Err(error) if error.kind() == io::ErrorKind::NotFound => Vec::new(),
            Err(_) => return Self::default(),
        };
        let mut history = Self {
            path: Some(path.to_owned()),
            ..Self::default()
        };
        let text = String::from_utf8_lossy(&bytes);
        let mut lines = text.split('\n').filter(|l| !l.is_empty());
        let mut damaged = lines.next().is_some_and(|first| first != HEADER);
        if !damaged {
            for line in lines {
                match parse(line) {
                    Some((song, stats)) => {
                        history.songs.push(song);
                        history.stats.push(stats);
                    }
                    None => damaged = true,
                }
            }
        }
        if damaged && fs::copy(path, path.with_extension("bak")).is_err() {
            return Self::default();
        }
        history
    }

    fn list(&self) -> List {
        List {
            id: 0,
            name: String::new(),
            songs: self.songs.clone(),
        }
    }

    /// Counts one play of the song at `at`. False if it could not be saved.
    pub fn record<'a>(
        &mut self,
        at: usize,
        lookup: &Lookup,
        song_at: impl Fn(usize) -> &'a Song,
    ) -> bool {
        let Some(path) = self.path.clone() else {
            return false;
        };
        let found = resolve(&self.list(), lookup, &song_at)
            .iter()
            .find(|m| m.song == at)
            .map(|m| m.entry);
        let mut songs = self.songs.clone();
        let mut stats = self.stats.clone();
        let next = stats.iter().map(|s| s.last).max().unwrap_or(0) + 1;
        let current = SavedSong::of(song_at(at));
        if let Some(entry) = found {
            songs[entry] = current;
            stats[entry] = Stats {
                count: stats[entry].count.saturating_add(1),
                last: next,
            };
        } else {
            if songs.len() >= KEPT
                && let Some(drop) =
                    (0..stats.len()).min_by_key(|&i| (stats[i].count, stats[i].last))
            {
                songs.remove(drop);
                stats.remove(drop);
            }
            songs.push(current);
            stats.push(Stats {
                count: 1,
                last: next,
            });
        }
        let mut text = format!("{HEADER}\n");
        for (s, st) in songs.iter().zip(&stats) {
            text += &format!(
                "H\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\n",
                st.count,
                st.last,
                s.id,
                s.duration_ms,
                escape(&s.folder_path),
                escape(&s.file_name),
                escape(&s.title),
                escape(&s.artist),
            );
        }
        if save(&path, &text).is_err() {
            return false;
        }
        self.songs = songs;
        self.stats = stats;
        true
    }

    /// Library positions of the recently played songs, newest first, or of the most
    /// played, ties by the newest.
    pub fn shown<'a>(
        &self,
        most: bool,
        lookup: &Lookup,
        song_at: impl Fn(usize) -> &'a Song,
    ) -> Vec<usize> {
        let mut hits = resolve(&self.list(), lookup, &song_at);
        hits.sort_by_key(|m| {
            let s = self.stats[m.entry];
            Reverse((if most { s.count } else { 0 }, s.last))
        });
        hits.iter().take(SHOWN).map(|m| m.song).collect()
    }
}

fn parse(line: &str) -> Option<(SavedSong, Stats)> {
    let fields: Vec<&str> = line.split('\t').collect();
    let ["H", count, last, id, duration, folder, file, title, artist] = fields.as_slice() else {
        return None;
    };
    let song = SavedSong {
        id: id.parse().ok()?,
        duration_ms: duration.parse().ok()?,
        folder_path: unescape(folder),
        file_name: unescape(file),
        title: unescape(title),
        artist: unescape(artist),
    };
    let stats = Stats {
        count: count.parse().ok()?,
        last: last.parse().ok()?,
    };
    Some((song, stats))
}
