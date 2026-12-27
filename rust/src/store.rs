//! Favorites and playlists: a small text file, and the matching of its entries
//! to the songs that are in the library now.

use std::collections::{HashMap, HashSet};
use std::fs;
use std::io::{self, Write};
use std::path::{Path, PathBuf};

use crate::Song;
use crate::normalize::normalize;

/// The id of the favorites list. User playlists start at 1.
pub const FAVORITES: i64 = 0;
const HEADER: &str = "music-collections 1";
/// Rescans can change a duration slightly.
const DURATION_SLACK_MS: i64 = 2000;

/// What is remembered about a saved song, enough to find it again after a rescan.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SavedSong {
    pub(crate) id: i64,
    pub(crate) duration_ms: i64,
    pub(crate) folder_path: String,
    pub(crate) file_name: String,
    pub(crate) title: String,
    pub(crate) artist: String,
}

impl SavedSong {
    pub(crate) fn of(song: &Song) -> Self {
        Self {
            id: song.id,
            duration_ms: song.duration_ms,
            folder_path: song.folder_path.clone(),
            file_name: song.file_name.clone(),
            title: song.title.clone(),
            artist: song.artist.clone(),
        }
    }
}

#[derive(Clone, Debug)]
pub struct List {
    pub id: i64,
    /// Empty for favorites.
    pub name: String,
    pub songs: Vec<SavedSong>,
}

/// Lookup tables over the current library.
#[derive(Default)]
pub struct Lookup {
    by_id: HashMap<i64, usize>,
    by_file: HashMap<(String, String), usize>,
    by_tags: HashMap<(String, String), Vec<usize>>,
}

impl Lookup {
    /// Where the song with this id is in the library.
    pub(crate) fn position(&self, id: i64) -> Option<usize> {
        self.by_id.get(&id).copied()
    }

    pub fn build<'a>(songs: impl Iterator<Item = &'a Song>) -> Self {
        let mut lookup = Self::default();
        for (at, song) in songs.enumerate() {
            lookup.by_id.insert(song.id, at);
            if !song.file_name.is_empty() {
                let file = (song.folder_path.clone(), song.file_name.clone());
                lookup.by_file.insert(file, at);
            }
            let tags = (normalize(&song.title), normalize(&song.artist));
            lookup.by_tags.entry(tags).or_default().push(at);
        }
        lookup
    }
}

/// One saved entry that has a song in the library.
pub struct Match {
    pub(crate) entry: usize,
    pub song: usize,
    /// Found at the same file, not only by its tags.
    same_file: bool,
}

/// The entries of `list` whose song exists, in list order. Each song appears once.
///
/// The same file wins (checked against title or duration, in case another song
/// took its name). Otherwise title, artist and duration find a moved or renamed
/// file. MediaStore ids only break ties, as they can be reused.
pub fn resolve<'a>(
    list: &List,
    lookup: &Lookup,
    song_at: impl Fn(usize) -> &'a Song,
) -> Vec<Match> {
    let close = |a: i64, b: i64| a.abs_diff(b) <= DURATION_SLACK_MS as u64;
    let mut found: Vec<Option<(usize, bool)>> = vec![None; list.songs.len()];
    let mut claimed = HashSet::new();

    for (entry, saved) in list.songs.iter().enumerate() {
        let file = (saved.folder_path.clone(), saved.file_name.clone());
        if let Some(&at) = lookup.by_file.get(&file) {
            let song = song_at(at);
            let plausible = close(song.duration_ms, saved.duration_ms)
                || normalize(&song.title) == normalize(&saved.title);
            if plausible && claimed.insert(at) {
                found[entry] = Some((at, true));
            }
        }
    }

    for (entry, saved) in list.songs.iter().enumerate() {
        if found[entry].is_some() {
            continue;
        }
        let tags = (normalize(&saved.title), normalize(&saved.artist));
        let Some(candidates) = lookup.by_tags.get(&tags) else {
            continue;
        };
        let fits = |&at: &usize| {
            !claimed.contains(&at) && close(song_at(at).duration_ms, saved.duration_ms)
        };
        let by_id = lookup.by_id.get(&saved.id).copied();
        let best = by_id
            .filter(|at| candidates.contains(at) && fits(at))
            .or_else(|| candidates.iter().copied().find(fits));
        if let Some(at) = best {
            claimed.insert(at);
            found[entry] = Some((at, false));
        }
    }

    found
        .into_iter()
        .enumerate()
        .filter_map(|(entry, hit)| {
            hit.map(|(song, same_file)| Match {
                entry,
                song,
                same_file,
            })
        })
        .collect()
}

#[derive(Clone, Debug)]
struct Data {
    next_id: i64,
    /// Favorites first, then playlists in the order they were made.
    lists: Vec<List>,
}

impl Default for Data {
    fn default() -> Self {
        Self {
            next_id: 1,
            lists: vec![List {
                id: FAVORITES,
                name: String::new(),
                songs: Vec::new(),
            }],
        }
    }
}

#[derive(Default)]
pub struct Store {
    /// None until opened, or when the file could not be read: nothing is written then.
    path: Option<PathBuf>,
    data: Data,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum AddResult {
    Added,
    AlreadyThere,
    /// The list or song is gone, or the file could not be written.
    Failed,
}

impl Store {
    /// Loads the file. A missing file is an empty store. A damaged one is copied
    /// aside first, so nothing is lost when it is next written.
    pub fn open(path: &Path) -> Self {
        let bytes = match fs::read(path) {
            Ok(bytes) => bytes,
            Err(error) if error.kind() == io::ErrorKind::NotFound => Vec::new(),
            Err(_) => return Self::default(),
        };
        let (data, damaged) = parse(&String::from_utf8_lossy(&bytes));
        if damaged && fs::copy(path, path.with_extension("bak")).is_err() {
            return Self::default();
        }
        Self {
            path: Some(path.to_owned()),
            data,
        }
    }

    pub fn lists(&self) -> &[List] {
        &self.data.lists
    }

    pub fn list(&self, id: i64) -> Option<&List> {
        self.data.lists.iter().find(|l| l.id == id)
    }

    /// Applies `change` and keeps it only if it could be written.
    fn commit(&mut self, change: impl FnOnce(&mut Data)) -> bool {
        let Some(path) = &self.path else {
            return false;
        };
        let mut data = self.data.clone();
        change(&mut data);
        if write(path, &data).is_err() {
            return false;
        }
        self.data = data;
        true
    }

    fn change_list(&mut self, id: i64, change: impl FnOnce(&mut List)) -> bool {
        self.list(id).is_some()
            && self.commit(|data| {
                if let Some(list) = data.lists.iter_mut().find(|l| l.id == id) {
                    change(list);
                }
            })
    }

    pub fn create(&mut self, name: &str) -> Option<i64> {
        let name = name.trim().to_owned();
        let id = self.data.next_id;
        let created = !name.is_empty()
            && self.commit(|data| {
                data.next_id += 1;
                data.lists.push(List {
                    id,
                    name,
                    songs: Vec::new(),
                });
            });
        created.then_some(id)
    }

    pub fn rename(&mut self, id: i64, name: &str) -> bool {
        let name = name.trim().to_owned();
        id != FAVORITES && !name.is_empty() && self.change_list(id, |list| list.name = name)
    }

    pub fn delete(&mut self, id: i64) -> bool {
        id != FAVORITES
            && self.list(id).is_some()
            && self.commit(|data| data.lists.retain(|l| l.id != id))
    }

    pub fn add<'a>(
        &mut self,
        id: i64,
        song_id: i64,
        lookup: &Lookup,
        song_at: impl Fn(usize) -> &'a Song,
    ) -> AddResult {
        let (Some(list), Some(&at)) = (self.list(id), lookup.by_id.get(&song_id)) else {
            return AddResult::Failed;
        };
        if resolve(list, lookup, &song_at).iter().any(|m| m.song == at) {
            return AddResult::AlreadyThere;
        }
        let saved = SavedSong::of(song_at(at));
        if self.change_list(id, |list| list.songs.push(saved)) {
            AddResult::Added
        } else {
            AddResult::Failed
        }
    }

    pub fn remove<'a>(
        &mut self,
        id: i64,
        song_id: i64,
        lookup: &Lookup,
        song_at: impl Fn(usize) -> &'a Song,
    ) -> bool {
        let Some(&at) = lookup.by_id.get(&song_id) else {
            return false;
        };
        self.change_list(id, |list| {
            // A second saved copy of the song must not take the removed one's place.
            while let Some(hit) = resolve(list, lookup, &song_at)
                .iter()
                .find(|m| m.song == at)
            {
                list.songs.remove(hit.entry);
            }
        })
    }

    /// Puts the shown songs of a playlist in the order of `order`, which must name
    /// each of them once. Hidden entries keep their places.
    pub fn reorder<'a>(
        &mut self,
        id: i64,
        order: &[i64],
        lookup: &Lookup,
        song_at: impl Fn(usize) -> &'a Song,
    ) -> bool {
        let Some(list) = self.list(id).filter(|_| id != FAVORITES) else {
            return false;
        };
        let hits = resolve(list, lookup, &song_at);
        let entry_of: HashMap<i64, usize> =
            hits.iter().map(|m| (song_at(m.song).id, m.entry)).collect();
        let mut seen = HashSet::new();
        if order.len() != hits.len()
            || !order
                .iter()
                .all(|id| entry_of.contains_key(id) && seen.insert(*id))
        {
            return false;
        }
        let mut songs = list.songs.clone();
        for (slot, song) in hits.iter().zip(order) {
            songs[slot.entry] = list.songs[entry_of[song]].clone();
        }
        self.change_list(id, |list| list.songs = songs)
    }

    /// Brings ids and tags up to date for entries still at the same file. Entries
    /// without a song, for example on a removed SD card, stay as they are.
    pub fn refresh<'a>(&mut self, lookup: &Lookup, song_at: impl Fn(usize) -> &'a Song) {
        let mut updates = Vec::new();
        for (list_at, list) in self.data.lists.iter().enumerate() {
            for hit in resolve(list, lookup, &song_at) {
                let current = SavedSong::of(song_at(hit.song));
                if hit.same_file && list.songs[hit.entry] != current {
                    updates.push((list_at, hit.entry, current));
                }
            }
        }
        if !updates.is_empty() {
            // If writing fails the old entries still resolve; the next scan retries.
            self.commit(|data| {
                for (list, entry, saved) in updates {
                    data.lists[list].songs[entry] = saved;
                }
            });
        }
    }
}

pub(crate) fn escape(text: &str) -> String {
    text.replace('\\', "\\\\")
        .replace('\t', "\\t")
        .replace('\n', "\\n")
        .replace('\r', "\\r")
}

pub(crate) fn unescape(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut chars = text.chars();
    while let Some(c) = chars.next() {
        if c != '\\' {
            out.push(c);
            continue;
        }
        match chars.next() {
            Some('t') => out.push('\t'),
            Some('n') => out.push('\n'),
            Some('r') => out.push('\r'),
            Some(other) => out.push(other),
            None => {}
        }
    }
    out
}

/// The data, and whether anything in the text could not be understood.
fn parse(text: &str) -> (Data, bool) {
    let mut data = Data::default();
    let mut lines = text.split('\n').filter(|l| !l.is_empty());
    match lines.next() {
        None => return (data, false),
        Some(HEADER) => {}
        Some(_) => return (data, true),
    }
    let mut damaged = false;
    // Index of the list that the following songs belong to.
    let mut current = None;
    for line in lines {
        let fields: Vec<&str> = line.split('\t').collect();
        let ok = match fields.as_slice() {
            ["N", next] => next
                .parse()
                .map(|n: i64| data.next_id = data.next_id.max(n))
                .is_ok(),
            ["P", id, name] => {
                current = match id.parse::<i64>() {
                    Ok(FAVORITES) => Some(0),
                    Ok(id) if id > 0 && data.lists.iter().all(|l| l.id != id) => {
                        data.next_id = data.next_id.max(id.saturating_add(1));
                        data.lists.push(List {
                            id,
                            name: unescape(name),
                            songs: Vec::new(),
                        });
                        Some(data.lists.len() - 1)
                    }
                    _ => None,
                };
                current.is_some()
            }
            ["S", id, duration, path, file, title, artist] => {
                match (current, id.parse(), duration.parse()) {
                    (Some(list), Ok(id), Ok(duration_ms)) => {
                        data.lists[list].songs.push(SavedSong {
                            id,
                            duration_ms,
                            folder_path: unescape(path),
                            file_name: unescape(file),
                            title: unescape(title),
                            artist: unescape(artist),
                        });
                        true
                    }
                    _ => false,
                }
            }
            _ => false,
        };
        damaged |= !ok;
    }
    (data, damaged)
}

/// Writes beside the file and renames over it, so a crash leaves a complete file.
fn write(path: &Path, data: &Data) -> io::Result<()> {
    let mut text = format!("{HEADER}\nN\t{}\n", data.next_id);
    for list in &data.lists {
        text += &format!("P\t{}\t{}\n", list.id, escape(&list.name));
        for s in &list.songs {
            text += &format!(
                "S\t{}\t{}\t{}\t{}\t{}\t{}\n",
                s.id,
                s.duration_ms,
                escape(&s.folder_path),
                escape(&s.file_name),
                escape(&s.title),
                escape(&s.artist),
            );
        }
    }
    save(path, &text)
}

/// Writes beside the file and renames over it.
pub(crate) fn save(path: &Path, text: &str) -> io::Result<()> {
    let temporary = path.with_extension("tmp");
    let mut file = fs::File::create(&temporary)?;
    file.write_all(text.as_bytes())?;
    file.sync_all()?;
    fs::rename(&temporary, path)
}
