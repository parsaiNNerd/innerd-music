//! The favorites, playlist and play history calls of [SongLibrary].

use std::collections::HashSet;
use std::path::Path;
use std::sync::{MutexGuard, PoisonError};

use crate::SongLibrary;
use crate::history::History;
use crate::normalize::{normalize, sort_key};
use crate::store::{AddResult, FAVORITES, Store, resolve};

#[derive(Clone, Debug, uniffi::Record)]
pub struct Playlist {
    /// 0 is favorites.
    pub id: i64,
    /// Empty for favorites.
    pub name: String,
    /// Only songs that are in the library now.
    pub song_count: u32,
    /// Songs for the cover: one, or one of each of up to four albums for a collage.
    pub cover_ids: Vec<i64>,
}

/// Ids of the two lists made from the play history.
pub const RECENT: i64 = -1;
pub const MOST: i64 = -2;

impl SongLibrary {
    fn store(&self) -> MutexGuard<'_, Store> {
        self.store.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn history(&self) -> MutexGuard<'_, History> {
        self.history.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

#[uniffi::export]
impl SongLibrary {
    /// Loads favorites and playlists from the file at `path`, where changes are saved.
    pub fn open_store(&self, path: String) {
        *self.store() = Store::open(Path::new(&path));
    }

    /// Loads the play history from the file at `path`.
    pub fn open_history(&self, path: String) {
        *self.history() = History::open(Path::new(&path));
    }

    /// Counts a play. False for a song outside the library or when saving fails.
    pub fn record_play(&self, song_id: i64) -> bool {
        let index = self.read();
        index.lookup.position(song_id).is_some_and(|at| {
            self.history()
                .record(at, &index.lookup, |at| index.song(at))
        })
    }

    /// Favorites, recently played and most played, then playlists A to Z, keeping
    /// those whose shown name contains `text`.
    pub fn playlists(
        &self,
        text: String,
        favorites_label: String,
        recent_label: String,
        most_label: String,
    ) -> Vec<Playlist> {
        let needle = normalize(&text);
        let index = self.read();
        let described = |id: i64, name: &str, at: Vec<usize>| {
            let mut albums = HashSet::new();
            let mut cover_ids: Vec<i64> = at
                .iter()
                .map(|&at| index.song(at))
                .filter(|s| albums.insert(s.album_art_uri.as_str()))
                .map(|s| s.id)
                .take(4)
                .collect();
            if cover_ids.len() < 2 {
                cover_ids.truncate(1);
            }
            Playlist {
                id,
                name: name.to_owned(),
                song_count: at.len() as u32,
                cover_ids,
            }
        };
        let matches = |name: &str| normalize(name).contains(&needle);
        let mut fixed = Vec::new();
        let mut own: Vec<(String, Playlist)> = Vec::new();
        {
            let store = self.store();
            for list in store.lists() {
                let songs = resolve(list, &index.lookup, |at| index.song(at))
                    .iter()
                    .map(|m| m.song)
                    .collect();
                if list.id == FAVORITES {
                    if matches(&favorites_label) {
                        fixed.push(described(FAVORITES, "", songs));
                    }
                } else if matches(&list.name) {
                    let key = sort_key(&normalize(&list.name));
                    own.push((key, described(list.id, &list.name, songs)));
                }
            }
        }
        let history = self.history();
        for (id, label, most) in [(RECENT, &recent_label, false), (MOST, &most_label, true)] {
            if matches(label) {
                let songs = history.shown(most, &index.lookup, |at| index.song(at));
                fixed.push(described(id, "", songs));
            }
        }
        own.sort_by(|a, b| (&a.0, a.1.id).cmp(&(&b.0, b.1.id)));
        fixed.extend(own.into_iter().map(|(_, playlist)| playlist));
        fixed
    }

    /// Ids of the songs of a playlist in its order, or of a smart list.
    pub fn playlist_songs(&self, id: i64) -> Vec<i64> {
        let index = self.read();
        let ids = |at: usize| index.song(at).id;
        if id == RECENT || id == MOST {
            return self
                .history()
                .shown(id == MOST, &index.lookup, |at| index.song(at))
                .into_iter()
                .map(ids)
                .collect();
        }
        self.store()
            .list(id)
            .map(|list| {
                resolve(list, &index.lookup, |at| index.song(at))
                    .iter()
                    .map(|m| ids(m.song))
                    .collect()
            })
            .unwrap_or_default()
    }

    /// Saves a new order of a user playlist's songs.
    pub fn reorder_playlist(&self, id: i64, song_ids: Vec<i64>) -> bool {
        let index = self.read();
        self.store()
            .reorder(id, &song_ids, &index.lookup, |at| index.song(at))
    }

    pub fn add_to_playlist(&self, id: i64, song_id: i64) -> AddResult {
        let index = self.read();
        self.store()
            .add(id, song_id, &index.lookup, |at| index.song(at))
    }

    /// False if the change could not be saved.
    pub fn remove_from_playlist(&self, id: i64, song_id: i64) -> bool {
        let index = self.read();
        self.store()
            .remove(id, song_id, &index.lookup, |at| index.song(at))
    }

    /// The new playlist's id, or None for a blank name or when saving fails.
    pub fn create_playlist(&self, name: String) -> Option<i64> {
        self.store().create(&name)
    }

    pub fn rename_playlist(&self, id: i64, name: String) -> bool {
        self.store().rename(id, &name)
    }

    pub fn delete_playlist(&self, id: i64) -> bool {
        self.store().delete(id)
    }
}

#[cfg(test)]
mod tests {
    use std::fs;
    use std::path::PathBuf;
    use std::sync::Arc;

    use super::*;
    use crate::Song;

    fn song(id: i64, title: &str, file: &str) -> Song {
        Song {
            id,
            title: title.into(),
            artist: "Artist".into(),
            album: String::new(),
            duration_ms: id.rem_euclid(100) * 10_000,
            date_added: 0,
            content_uri: String::new(),
            album_art_uri: String::new(),
            folder_name: "Music".into(),
            folder_path: "Music".into(),
            file_name: file.into(),
            track: 0,
        }
    }

    fn songs() -> Vec<Song> {
        vec![
            song(1, "one", "1.mp3"),
            song(2, "two", "2.mp3"),
            song(3, "three", "3.mp3"),
        ]
    }

    /// A fresh file for one test.
    fn file(test: &str) -> PathBuf {
        let directory =
            std::env::temp_dir().join(format!("musiccore-{}-{test}", std::process::id()));
        let _ = fs::remove_dir_all(&directory);
        fs::create_dir_all(&directory).unwrap();
        directory.join("collections.txt")
    }

    fn open(path: &Path, songs: Vec<Song>) -> Arc<SongLibrary> {
        let library = SongLibrary::new();
        library.open_store(path.to_string_lossy().into_owned());
        library.set_songs(songs);
        library
    }

    fn all(library: &SongLibrary) -> Vec<Playlist> {
        search(library, "")
    }

    fn search(library: &SongLibrary, text: &str) -> Vec<Playlist> {
        let mut found = library.playlists(
            text.into(),
            "Favorites".into(),
            "Recently played".into(),
            "Most played".into(),
        );
        // The older tests are about saved lists only.
        found.retain(|p| p.id >= 0);
        found
    }

    #[test]
    fn adds_in_order_without_duplicates_and_persists() {
        let path = file("add");
        let library = open(&path, songs());
        assert_eq!(library.add_to_playlist(FAVORITES, 3), AddResult::Added);
        assert_eq!(library.add_to_playlist(FAVORITES, 1), AddResult::Added);
        assert_eq!(
            library.add_to_playlist(FAVORITES, 3),
            AddResult::AlreadyThere
        );
        assert_eq!(library.add_to_playlist(FAVORITES, 99), AddResult::Failed);
        assert_eq!(library.add_to_playlist(42, 1), AddResult::Failed);
        assert_eq!(library.playlist_songs(FAVORITES), [3, 1]);
        let reopened = open(&path, songs());
        assert_eq!(reopened.playlist_songs(FAVORITES), [3, 1]);
    }

    #[test]
    fn removes_songs() {
        let path = file("remove");
        let library = open(&path, songs());
        library.add_to_playlist(FAVORITES, 1);
        library.add_to_playlist(FAVORITES, 2);
        assert!(library.remove_from_playlist(FAVORITES, 1));
        assert_eq!(open(&path, songs()).playlist_songs(FAVORITES), [2]);
    }

    #[test]
    fn creates_renames_deletes_and_orders_playlists() {
        let path = file("manage");
        let library = open(&path, songs());
        let b = library.create_playlist("  b list ".into()).unwrap();
        let a = library.create_playlist("A\tlist\\".into()).unwrap();
        let twin = library.create_playlist("b list".into()).unwrap();
        assert_eq!(library.create_playlist("   ".into()), None);
        let ids: Vec<i64> = all(&library).iter().map(|p| p.id).collect();
        assert_eq!(ids, [FAVORITES, a, b, twin]);

        assert!(library.rename_playlist(b, " zed ".into()));
        assert!(!library.rename_playlist(b, "  ".into()));
        assert!(!library.rename_playlist(FAVORITES, "x".into()));
        assert!(library.delete_playlist(twin));
        assert!(!library.delete_playlist(FAVORITES));
        assert!(!library.delete_playlist(twin));

        let reopened = open(&path, songs());
        let names: Vec<String> = all(&reopened).into_iter().map(|p| p.name).collect();
        assert_eq!(names, ["", "A\tlist\\", "zed"]);
        // Ids are not reused.
        assert!(reopened.create_playlist("new".into()).unwrap() > twin);
    }

    #[test]
    fn searches_playlists_by_name() {
        let library = open(&file("search"), songs());
        library.create_playlist("آهنگ‌های من".into()).unwrap();
        let find = |text: &str| search(&library, text).len();
        assert_eq!(find("اهنگهاي"), 1);
        assert_eq!(find("favo"), 1);
        assert_eq!(find("nothing"), 0);
    }

    #[test]
    fn finds_songs_again_after_a_rescan() {
        let path = file("rescan");
        let library = open(&path, songs());
        library.add_to_playlist(FAVORITES, 1);
        library.add_to_playlist(FAVORITES, 2);

        // New ids for the same files.
        let mut rescanned = songs();
        rescanned[0] = Song {
            id: 101,
            ..rescanned[0].clone()
        };
        // Moved to another folder, with a new id.
        rescanned[1] = Song {
            id: 102,
            folder_path: "Download".into(),
            ..rescanned[1].clone()
        };
        library.set_songs(rescanned);
        assert_eq!(library.playlist_songs(FAVORITES), [101, 102]);
    }

    #[test]
    fn follows_tags_edited_in_place() {
        let library = open(&file("retag"), songs());
        library.add_to_playlist(FAVORITES, 1);
        let mut edited = songs();
        edited[0].title = "renamed".into();
        library.set_songs(edited.clone());
        // Now moved as well: the refreshed title still finds it.
        edited[0].folder_path = "Other".into();
        library.set_songs(edited);
        assert_eq!(library.playlist_songs(FAVORITES), [1]);
    }

    #[test]
    fn hides_missing_songs_and_brings_them_back() {
        let path = file("missing");
        let library = open(&path, songs());
        let id = library.create_playlist("p".into()).unwrap();
        library.add_to_playlist(id, 1);
        library.add_to_playlist(id, 2);

        library.set_songs(songs().split_off(1));
        let shown = &all(&library)[1];
        assert_eq!((shown.song_count, shown.cover_ids.clone()), (1, vec![2]));
        assert_eq!(library.playlist_songs(id), [2]);

        // An id reused by another song does not match.
        library.set_songs(vec![song(1, "unrelated", "new.mp3")]);
        assert_eq!(library.playlist_songs(id), Vec::<i64>::new());
        assert!(all(&library)[1].cover_ids.is_empty());

        library.set_songs(songs());
        assert_eq!(library.playlist_songs(id), [1, 2]);
    }

    #[test]
    fn another_song_under_the_same_file_name_does_not_match() {
        let library = open(&file("replaced"), songs());
        library.add_to_playlist(FAVORITES, 1);
        library.set_songs(vec![song(50, "different", "1.mp3")]);
        assert!(library.playlist_songs(FAVORITES).is_empty());
    }

    #[test]
    fn identical_copies_stay_separate_entries() {
        let library = open(&file("copies"), Vec::new());
        let copy = Song {
            id: 201,
            file_name: "copy.mp3".into(),
            ..song(1, "one", "")
        };
        library.set_songs(vec![song(1, "one", "1.mp3"), copy]);
        assert_eq!(library.add_to_playlist(FAVORITES, 1), AddResult::Added);
        assert_eq!(library.add_to_playlist(FAVORITES, 201), AddResult::Added);
        assert!(library.remove_from_playlist(FAVORITES, 1));
        assert_eq!(library.playlist_songs(FAVORITES), [201]);
    }

    #[test]
    fn keeps_a_copy_of_a_damaged_file() {
        let path = file("damaged");
        fs::write(&path, "something else\n").unwrap();
        let library = open(&path, songs());
        assert_eq!(all(&library).len(), 1);
        assert_eq!(
            fs::read_to_string(path.with_extension("bak")).unwrap(),
            "something else\n"
        );
        assert_eq!(library.add_to_playlist(FAVORITES, 1), AddResult::Added);
    }

    #[test]
    fn changes_fail_when_nothing_can_be_saved() {
        let library = SongLibrary::new();
        library.set_songs(songs());
        assert_eq!(library.add_to_playlist(FAVORITES, 1), AddResult::Failed);
        assert_eq!(library.create_playlist("p".into()), None);
        assert!(library.playlist_songs(FAVORITES).is_empty());
    }

    fn played(path: &Path) -> Arc<SongLibrary> {
        let library = open(path, songs());
        library.open_history(
            path.with_file_name("history.txt")
                .to_string_lossy()
                .into_owned(),
        );
        library
    }

    #[test]
    fn history_orders_by_newest_and_by_count_and_persists() {
        let path = file("history");
        let library = played(&path);
        for id in [1, 1, 2, 3, 2] {
            assert!(library.record_play(id));
        }
        assert!(!library.record_play(99));
        let reopened = played(&path);
        assert_eq!(reopened.playlist_songs(RECENT), [2, 3, 1]);
        // 2 and 1 were both played twice; 2 more recently.
        assert_eq!(reopened.playlist_songs(MOST), [2, 1, 3]);
    }

    #[test]
    fn history_follows_a_moved_file() {
        let path = file("history-moved");
        let library = played(&path);
        library.record_play(1);
        let mut moved = songs();
        moved[0].id = 70;
        moved[0].folder_path = "Other".into();
        library.set_songs(moved);
        assert_eq!(library.playlist_songs(RECENT), [70]);
        assert!(library.record_play(70));
        assert_eq!(library.playlist_songs(MOST), [70]);
    }

    #[test]
    fn smart_lists_are_capped_and_listed_after_favorites() {
        let path = file("history-cap");
        let library = played(&path);
        let many: Vec<Song> = (1..=120)
            .map(|i| song(i, &format!("t{i}"), &format!("{i}.mp3")))
            .collect();
        library.set_songs(many);
        for id in 1..=120 {
            library.record_play(id);
        }
        assert_eq!(library.playlist_songs(RECENT).len(), 100);
        assert_eq!(library.playlist_songs(RECENT)[0], 120);
        let ids: Vec<i64> = library
            .playlists(String::new(), "f".into(), "r".into(), "m".into())
            .iter()
            .map(|p| p.id)
            .collect();
        assert_eq!(ids, [FAVORITES, RECENT, MOST]);
        assert!(!library.remove_from_playlist(RECENT, 120));
    }

    #[test]
    fn reorders_a_playlist_and_keeps_hidden_entries_in_place() {
        let path = file("reorder");
        let library = open(&path, songs());
        let id = library.create_playlist("p".into()).unwrap();
        for song in [1, 2, 3] {
            library.add_to_playlist(id, song);
        }
        assert!(library.reorder_playlist(id, vec![3, 1, 2]));
        assert_eq!(open(&path, songs()).playlist_songs(id), [3, 1, 2]);
        // Song 1, in the middle, is away while the other two are swapped.
        library.set_songs(songs().split_off(1));
        assert!(library.reorder_playlist(id, vec![2, 3]));
        library.set_songs(songs());
        assert_eq!(library.playlist_songs(id), [2, 1, 3]);
    }

    #[test]
    fn refuses_a_wrong_order() {
        let library = open(&file("wrong-order"), songs());
        let id = library.create_playlist("p".into()).unwrap();
        library.add_to_playlist(id, 1);
        library.add_to_playlist(id, 2);
        library.add_to_playlist(FAVORITES, 1);
        for order in [vec![1], vec![1, 1], vec![1, 3]] {
            assert!(!library.reorder_playlist(id, order));
        }
        assert!(!library.reorder_playlist(FAVORITES, vec![1]));
        assert_eq!(library.playlist_songs(id), [1, 2]);
    }
}
