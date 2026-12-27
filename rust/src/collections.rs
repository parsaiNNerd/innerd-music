//! The favorites and playlist calls of [SongLibrary].

use std::path::Path;
use std::sync::{MutexGuard, PoisonError};

use crate::SongLibrary;
use crate::normalize::{normalize, sort_key};
use crate::store::{AddResult, FAVORITES, List, Store, resolve};

#[derive(Clone, Debug, uniffi::Record)]
pub struct Playlist {
    /// 0 is favorites.
    pub id: i64,
    /// Empty for favorites.
    pub name: String,
    /// Only songs that are in the library now.
    pub song_count: u32,
    /// The first song, for its cover.
    pub song_id: Option<i64>,
}

impl SongLibrary {
    fn store(&self) -> MutexGuard<'_, Store> {
        self.store.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

#[uniffi::export]
impl SongLibrary {
    /// Loads favorites and playlists from the file at `path`, where changes are saved.
    pub fn open_store(&self, path: String) {
        *self.store() = Store::open(Path::new(&path));
    }

    /// Favorites first, then playlists A to Z, keeping those whose name contains
    /// `text`. `favorites_label` is the name shown for favorites.
    pub fn playlists(&self, text: String, favorites_label: String) -> Vec<Playlist> {
        let needle = normalize(&text);
        let index = self.read();
        let store = self.store();
        let mut shown: Vec<(&List, String)> = store
            .lists()
            .iter()
            .map(|list| {
                let name = if list.id == FAVORITES {
                    &favorites_label
                } else {
                    &list.name
                };
                (list, normalize(name))
            })
            .filter(|(_, name)| name.contains(&needle))
            .collect();
        shown.sort_by_cached_key(|(list, name)| (list.id != FAVORITES, sort_key(name), list.id));
        shown
            .into_iter()
            .map(|(list, _)| {
                let songs = resolve(list, &index.lookup, |at| index.song(at));
                Playlist {
                    id: list.id,
                    name: list.name.clone(),
                    song_count: songs.len() as u32,
                    song_id: songs.first().map(|m| index.song(m.song).id),
                }
            })
            .collect()
    }

    /// Ids of the songs of a playlist (or favorites), in the order they were added.
    pub fn playlist_songs(&self, id: i64) -> Vec<i64> {
        let index = self.read();
        let store = self.store();
        store
            .list(id)
            .map(|list| {
                resolve(list, &index.lookup, |at| index.song(at))
                    .iter()
                    .map(|m| index.song(m.song).id)
                    .collect()
            })
            .unwrap_or_default()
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
        library.playlists(String::new(), "Favorites".into())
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
        let find = |text: &str| library.playlists(text.into(), "Favorites".into()).len();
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
        assert_eq!((shown.song_count, shown.song_id), (1, Some(2)));
        assert_eq!(library.playlist_songs(id), [2]);

        // An id reused by another song does not match.
        library.set_songs(vec![song(1, "unrelated", "new.mp3")]);
        assert_eq!(library.playlist_songs(id), Vec::<i64>::new());
        assert_eq!(all(&library)[1].song_id, None);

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
}
