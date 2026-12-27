//! Song library index: search, sort and grouping. One call per operation from Kotlin.

mod collections;
mod groups;
mod history;
mod lyrics;
mod normalize;
mod store;

use std::sync::{Arc, Mutex, PoisonError, RwLock, RwLockReadGuard};

pub use collections::Playlist;
use groups::Groups;
pub use groups::{AlbumGroup, ArtistGroup, FolderGroup};
use history::History;
pub use lyrics::{LyricLine, Lyrics, read_lyrics};
use normalize::{normalize, sort_key};
pub use store::AddResult;
use store::{Lookup, Store};

uniffi::setup_scaffolding!();

#[derive(Clone, Debug, uniffi::Record)]
pub struct Song {
    pub id: i64,
    pub title: String,
    /// Empty when the file has no artist tag.
    pub artist: String,
    pub album: String,
    pub duration_ms: i64,
    /// Seconds since the Unix epoch.
    pub date_added: i64,
    pub content_uri: String,
    pub album_art_uri: String,
    /// Last part of the folder path.
    pub folder_name: String,
    /// Relative to the storage volume, prefixed by the volume id off the main storage.
    /// Identifies the folder; empty for the root of the main storage.
    pub folder_path: String,
    /// With the folder, how a saved song is found again after a rescan.
    pub file_name: String,
    /// As MediaStore gives it (disc * 1000 + track); 0 when unknown.
    pub track: u32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum SortOrder {
    /// A to Z.
    Title,
    /// A to Z, songs without an artist last.
    Artist,
    /// Newest first.
    DateAdded,
    /// Shortest first.
    Duration,
}

struct Entry {
    song: Song,
    title: String,
    artist: String,
    album: String,
}

/// Indices into `entries`, one list per sort order, computed once per library.
#[derive(Default)]
struct Index {
    entries: Vec<Entry>,
    by_title: Vec<usize>,
    by_artist: Vec<usize>,
    by_date: Vec<usize>,
    by_duration: Vec<usize>,
    groups: Groups,
    lookup: Lookup,
}

impl Index {
    fn song(&self, at: usize) -> &Song {
        &self.entries[at].song
    }

    fn build(songs: Vec<Song>) -> Self {
        let entries: Vec<Entry> = songs
            .into_iter()
            .map(|song| Entry {
                title: normalize(&song.title),
                artist: normalize(&song.artist),
                album: normalize(&song.album),
                song,
            })
            .collect();

        let titles: Vec<String> = entries.iter().map(|e| sort_key(&e.title)).collect();
        let artists: Vec<String> = entries.iter().map(|e| sort_key(&e.artist)).collect();
        let tie = |a: usize, b: usize| {
            titles[a]
                .cmp(&titles[b])
                .then(entries[a].song.id.cmp(&entries[b].song.id))
        };

        let mut by_title: Vec<usize> = (0..entries.len()).collect();
        by_title.sort_unstable_by(|&a, &b| tie(a, b));

        let mut by_artist = by_title.clone();
        by_artist.sort_unstable_by(|&a, &b| {
            (artists[a].is_empty(), &artists[a])
                .cmp(&(artists[b].is_empty(), &artists[b]))
                .then_with(|| tie(a, b))
        });

        let mut by_date = by_title.clone();
        by_date.sort_unstable_by(|&a, &b| {
            entries[b]
                .song
                .date_added
                .cmp(&entries[a].song.date_added)
                .then_with(|| tie(a, b))
        });

        let mut by_duration = by_title.clone();
        by_duration.sort_unstable_by(|&a, &b| {
            entries[a]
                .song
                .duration_ms
                .cmp(&entries[b].song.duration_ms)
                .then_with(|| tie(a, b))
        });

        let groups = Groups::build(by_title.iter().map(|&i| {
            let e = &entries[i];
            (&e.song, e.artist.as_str(), e.album.as_str())
        }));

        let lookup = Lookup::build(entries.iter().map(|e| &e.song));

        Self {
            lookup,
            groups,
            entries,
            by_title,
            by_artist,
            by_date,
            by_duration,
        }
    }

    fn query(&self, text: &str, sort: SortOrder) -> Vec<i64> {
        let needle = normalize(text);
        let order = match sort {
            SortOrder::Title => &self.by_title,
            SortOrder::Artist => &self.by_artist,
            SortOrder::DateAdded => &self.by_date,
            SortOrder::Duration => &self.by_duration,
        };
        order
            .iter()
            .map(|&i| &self.entries[i])
            .filter(|e| {
                needle.is_empty()
                    || e.title.contains(&needle)
                    || e.artist.contains(&needle)
                    || e.album.contains(&needle)
            })
            .map(|e| e.song.id)
            .collect()
    }
}

#[derive(Default, uniffi::Object)]
pub struct SongLibrary {
    index: RwLock<Index>,
    /// Locked after `index` when both are needed.
    store: Mutex<Store>,
    /// Locked after `store` when both are needed.
    history: Mutex<History>,
}

impl SongLibrary {
    fn read(&self) -> RwLockReadGuard<'_, Index> {
        self.index.read().unwrap_or_else(PoisonError::into_inner)
    }
}

#[uniffi::export]
impl SongLibrary {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self::default())
    }

    /// Replaces the whole library.
    pub fn set_songs(&self, songs: Vec<Song>) {
        let index = Index::build(songs);
        *self.index.write().unwrap_or_else(PoisonError::into_inner) = index;
        let index = self.read();
        self.store
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .refresh(&index.lookup, |at| index.song(at));
    }

    /// Ids of songs whose title, artist or album contains `text`, in `sort` order.
    /// An empty `text` returns every song.
    pub fn query(&self, text: String, sort: SortOrder) -> Vec<i64> {
        self.read().query(&text, sort)
    }

    /// Artists whose name contains `text`, A to Z, songs without an artist last.
    /// `unknown_label` is the name shown for those songs, so search finds them.
    pub fn artists(&self, text: String, unknown_label: String) -> Vec<ArtistGroup> {
        self.read().groups.artists(&text, &unknown_label)
    }

    /// Folders whose name or path contains `text`, A to Z.
    pub fn folders(&self, text: String) -> Vec<FolderGroup> {
        self.read().groups.folders(&text)
    }

    /// Albums whose name or artist contains `text`, A to Z, songs without an album last.
    pub fn albums(&self, text: String, unknown_label: String) -> Vec<AlbumGroup> {
        self.read().groups.albums(&text, &unknown_label)
    }

    /// Ids of the songs of the album with this `key`, by track number, then title.
    pub fn album_songs(&self, key: String) -> Vec<i64> {
        self.read().groups.album_songs(&key)
    }

    /// Ids of the songs of the artist with this `key`, by title.
    pub fn artist_songs(&self, key: String) -> Vec<i64> {
        self.read().groups.artist_songs(&key)
    }

    /// Ids of the songs directly in the folder at `path`, by title.
    pub fn folder_songs(&self, path: String) -> Vec<i64> {
        self.read().groups.folder_songs(&path)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn song(id: i64, title: &str, artist: &str, album: &str, duration: i64, added: i64) -> Song {
        Song {
            id,
            title: title.into(),
            artist: artist.into(),
            album: album.into(),
            duration_ms: duration,
            date_added: added,
            content_uri: String::new(),
            album_art_uri: String::new(),
            folder_name: "Music".into(),
            folder_path: "Music".into(),
            file_name: format!("{id}.mp3"),
            track: 0,
        }
    }

    fn library() -> Arc<SongLibrary> {
        let library = SongLibrary::new();
        library.set_songs(vec![
            song(1, "banana", "Zed", "Fruit", 300, 10),
            song(2, "Apple", "", "Fruit", 100, 30),
            song(3, "cherry", "amy", "Red", 200, 20),
            song(4, "دلتنگی", "علی کریمی", "می\u{200C}خانه", 400, 5),
        ]);
        library
    }

    fn all(sort: SortOrder) -> Vec<i64> {
        library().query(String::new(), sort)
    }

    fn search(text: &str) -> Vec<i64> {
        library().query(text.into(), SortOrder::Title)
    }

    #[test]
    fn sorts_by_title_ignoring_case() {
        assert_eq!(all(SortOrder::Title), [2, 1, 3, 4]);
    }

    #[test]
    fn sorts_by_artist_with_unknown_last() {
        assert_eq!(all(SortOrder::Artist), [3, 1, 4, 2]);
    }

    #[test]
    fn sorts_by_date_newest_first() {
        assert_eq!(all(SortOrder::DateAdded), [2, 3, 1, 4]);
    }

    #[test]
    fn sorts_by_duration_shortest_first() {
        assert_eq!(all(SortOrder::Duration), [2, 3, 1, 4]);
    }

    #[test]
    fn searches_title_artist_and_album() {
        assert_eq!(search("BAN"), [1]);
        assert_eq!(search("amy"), [3]);
        assert_eq!(search("fruit"), [2, 1]);
    }

    #[test]
    fn searches_with_persian_variants() {
        assert_eq!(search("علي كريمي"), [4]);
        assert_eq!(search("میخانه"), [4]);
        assert_eq!(search("دِلتنگي"), [4]);
    }

    #[test]
    fn search_without_match_is_empty() {
        assert!(search("nothing here").is_empty());
        assert!(
            SongLibrary::new()
                .query(String::new(), SortOrder::Title)
                .is_empty()
        );
    }

    #[test]
    fn replaces_the_library() {
        let library = library();
        library.set_songs(vec![song(9, "only", "", "", 1, 1)]);
        assert_eq!(library.query(String::new(), SortOrder::Title), [9]);
    }

    fn placed(id: i64, title: &str, artist: &str, path: &str) -> Song {
        Song {
            folder_name: path.rsplit('/').next().unwrap_or_default().into(),
            folder_path: path.into(),
            ..song(id, title, artist, "", 1, 1)
        }
    }

    fn grouped() -> Arc<SongLibrary> {
        let library = SongLibrary::new();
        library.set_songs(vec![
            placed(1, "d", "Zed", "Music/Rock"),
            placed(2, "c", "علي كريمي", "Download/Rock"),
            placed(3, "b", "علی کریمی", "Music/پاپ"),
            placed(4, "a", "", "Music/Rock"),
            placed(5, "e", "amy", "1A2B-3C4D/Music/Rock"),
            placed(6, "f", "ZED", "Music/Jazz"),
        ]);
        library
    }

    fn artist_rows(text: &str) -> Vec<(String, u32, i64)> {
        grouped()
            .artists(text.into(), "Unknown".into())
            .into_iter()
            .map(|a| (a.name, a.song_count, a.song_id))
            .collect()
    }

    fn folder_paths(text: &str) -> Vec<String> {
        grouped()
            .folders(text.into())
            .into_iter()
            .map(|f| f.path)
            .collect()
    }

    #[test]
    fn groups_artists_in_order_with_counts_and_unknown_last() {
        assert_eq!(
            artist_rows(""),
            [
                ("amy".to_string(), 1, 5),
                ("Zed".to_string(), 2, 1),
                ("علی کریمی".to_string(), 2, 3),
                (String::new(), 1, 4),
            ]
        );
    }

    #[test]
    fn searches_artists_with_normalization_and_unknown_label() {
        assert_eq!(artist_rows("zE").len(), 1);
        assert_eq!(artist_rows("كريمي")[0].1, 2);
        assert_eq!(artist_rows("unkn"), [(String::new(), 1, 4)]);
        assert!(artist_rows("nobody").is_empty());
    }

    #[test]
    fn lists_artist_songs_by_title() {
        let library = grouped();
        let artists = library.artists(String::new(), "Unknown".into());
        assert_eq!(library.artist_songs(artists[1].key.clone()), [1, 6]);
        assert_eq!(library.artist_songs(artists[2].key.clone()), [3, 2]);
        assert_eq!(library.artist_songs(String::new()), [4]);
        assert!(library.artist_songs("missing".into()).is_empty());
    }

    #[test]
    fn keeps_same_named_folders_apart_and_orders_them() {
        assert_eq!(
            folder_paths(""),
            [
                "Music/Jazz",
                "1A2B-3C4D/Music/Rock",
                "Download/Rock",
                "Music/Rock",
                "Music/پاپ",
            ]
        );
        let folders = grouped().folders(String::new());
        let shared: Vec<bool> = folders.iter().map(|f| f.shares_name).collect();
        assert_eq!(shared, [false, true, true, true, false]);
        assert_eq!(folders[3].song_count, 2);
        assert_eq!(folders[3].song_id, 4);
    }

    #[test]
    fn searches_folders_by_name_and_path() {
        assert_eq!(folder_paths("jaz"), ["Music/Jazz"]);
        assert_eq!(folder_paths("download"), ["Download/Rock"]);
        assert_eq!(folder_paths("پاپ"), ["Music/پاپ"]);
        assert!(folder_paths("nothing").is_empty());
    }

    #[test]
    fn lists_folder_songs_by_title() {
        let library = grouped();
        assert_eq!(library.folder_songs("Music/Rock".into()), [4, 1]);
        assert_eq!(library.folder_songs("Download/Rock".into()), [2]);
        assert!(library.folder_songs("Music".into()).is_empty());
    }

    fn on_album(id: i64, title: &str, artist: &str, album: &str, track: u32) -> Song {
        Song {
            track,
            ..song(id, title, artist, album, 1, 1)
        }
    }

    fn albums_library() -> Arc<SongLibrary> {
        let library = SongLibrary::new();
        library.set_songs(vec![
            on_album(1, "a", "Zed", "Hits", 0),
            on_album(2, "b", "amy", "Hits", 2),
            on_album(3, "c", "amy", "hits", 1),
            on_album(4, "d", "", "", 0),
            on_album(5, "e", "Zed", "<unknown>", 0),
            on_album(6, "f", "علي كريمي", "پاییز", 0),
            on_album(7, "g", "علی کریمی", "پاییز", 0),
            on_album(8, "h", "amy", "Blue", 0),
        ]);
        library
    }

    fn album_rows(text: &str) -> Vec<(String, String, u32, i64)> {
        albums_library()
            .albums(text.into(), "Unknown".into())
            .into_iter()
            .map(|a| (a.name, a.artist, a.song_count, a.song_id))
            .collect()
    }

    fn row(name: &str, artist: &str, count: u32, id: i64) -> (String, String, u32, i64) {
        (name.into(), artist.into(), count, id)
    }

    #[test]
    fn groups_albums_by_name_and_artist_with_unknown_last() {
        assert_eq!(
            album_rows(""),
            [
                row("Blue", "amy", 1, 8),
                row("Hits", "amy", 2, 3),
                row("Hits", "Zed", 1, 1),
                row("پاییز", "علي كريمي", 2, 6),
                row("", "", 2, 4),
            ]
        );
    }

    #[test]
    fn searches_albums_by_name_and_artist() {
        assert_eq!(album_rows("HIT").len(), 2);
        assert_eq!(album_rows("zed"), [row("Hits", "Zed", 1, 1)]);
        assert_eq!(album_rows("كريمي")[0].2, 2);
        assert_eq!(album_rows("پاييز").len(), 1);
        assert_eq!(album_rows("unkn"), [row("", "", 2, 4)]);
        assert!(album_rows("nobody").is_empty());
    }

    #[test]
    fn orders_album_songs_by_disc_and_track_then_title() {
        let library = SongLibrary::new();
        library.set_songs(vec![
            on_album(1, "a", "x", "y", 0),
            on_album(2, "b", "x", "y", 2001),
            on_album(3, "c", "x", "y", 2),
            on_album(4, "d", "x", "y", 1001),
            on_album(5, "0", "x", "y", 0),
        ]);
        let albums = library.albums(String::new(), "Unknown".into());
        assert_eq!(albums[0].song_id, 4);
        assert_eq!(library.album_songs(albums[0].key.clone()), [4, 3, 2, 5, 1]);
        assert!(library.album_songs("missing".into()).is_empty());
    }

    #[test]
    fn treats_standard_folder_names_as_no_album() {
        let in_folder = |id: i64, album: &str, path: &str| Song {
            album: album.into(),
            ..placed(id, "t", "x", path)
        };
        let library = SongLibrary::new();
        library.set_songs(vec![
            in_folder(1, "Download", "Download"),
            in_folder(2, "Music", "1A2B-3C4D/Music"),
            in_folder(3, "0", ""),
            in_folder(4, "Abbey Road", "Music/Abbey Road"),
            in_folder(5, "Music", "Stuff/Old/Music"),
        ]);
        let albums = library.albums(String::new(), "Unknown".into());
        let names: Vec<(&str, u32)> = albums
            .iter()
            .map(|a| (a.name.as_str(), a.song_count))
            .collect();
        assert_eq!(names, [("Abbey Road", 1), ("Music", 1), ("", 3)]);
        assert_eq!(library.album_songs(String::new()), [1, 2, 3]);
    }

    #[test]
    fn empty_library_has_no_groups() {
        let library = SongLibrary::new();
        assert!(library.artists(String::new(), "Unknown".into()).is_empty());
        assert!(library.folders(String::new()).is_empty());
        assert!(library.albums(String::new(), "Unknown".into()).is_empty());
    }
}
