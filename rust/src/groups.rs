//! Artist and folder groups, built once per library.

use std::collections::HashMap;

use crate::Song;
use crate::normalize::{normalize, sort_key};

#[derive(Clone, Debug, uniffi::Record)]
pub struct ArtistGroup {
    /// Normalized name; spelling variants share it. Empty for songs without an artist.
    pub key: String,
    /// As tagged; empty for songs without an artist.
    pub name: String,
    pub song_count: u32,
    /// A song of this group, for its cover.
    pub song_id: i64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FolderGroup {
    pub name: String,
    pub path: String,
    /// Another folder has the same name, so the path is needed to tell them apart.
    pub shares_name: bool,
    pub song_count: u32,
    /// A song of this group, for its cover.
    pub song_id: i64,
}

struct Group<T> {
    info: T,
    /// Normalized texts that search looks in.
    name: String,
    path: String,
    songs: Vec<i64>,
}

#[derive(Default)]
pub struct Groups {
    artists: Vec<Group<ArtistGroup>>,
    folders: Vec<Group<FolderGroup>>,
}

impl Groups {
    /// `songs` come in title order, each with its normalized artist.
    pub fn build<'a>(songs: impl Iterator<Item = (&'a Song, &'a str)>) -> Self {
        let mut artists: Vec<Group<ArtistGroup>> = Vec::new();
        let mut folders: Vec<Group<FolderGroup>> = Vec::new();
        let mut artist_at: HashMap<&str, usize> = HashMap::new();
        let mut folder_at: HashMap<&str, usize> = HashMap::new();

        for (song, artist) in songs {
            let at = *artist_at.entry(artist).or_insert_with(|| {
                artists.push(Group {
                    info: ArtistGroup {
                        key: artist.to_owned(),
                        name: if artist.is_empty() {
                            String::new()
                        } else {
                            song.artist.trim().to_owned()
                        },
                        song_count: 0,
                        song_id: song.id,
                    },
                    name: artist.to_owned(),
                    path: String::new(),
                    songs: Vec::new(),
                });
                artists.len() - 1
            });
            artists[at].songs.push(song.id);
            artists[at].info.song_count += 1;

            let at = *folder_at.entry(&song.folder_path).or_insert_with(|| {
                folders.push(Group {
                    info: FolderGroup {
                        name: song.folder_name.clone(),
                        path: song.folder_path.clone(),
                        shares_name: false,
                        song_count: 0,
                        song_id: song.id,
                    },
                    name: normalize(&song.folder_name),
                    path: normalize(&song.folder_path),
                    songs: Vec::new(),
                });
                folders.len() - 1
            });
            folders[at].songs.push(song.id);
            folders[at].info.song_count += 1;
        }

        artists.sort_by_cached_key(|g| (g.name.is_empty(), sort_key(&g.name)));
        folders.sort_by_cached_key(|g| (sort_key(&g.name), sort_key(&g.path), g.info.path.clone()));

        let mut names: HashMap<String, u32> = HashMap::new();
        for folder in &folders {
            *names.entry(folder.name.clone()).or_default() += 1;
        }
        for folder in &mut folders {
            folder.info.shares_name = names[&folder.name] > 1;
        }

        Self { artists, folders }
    }

    pub fn artists(&self, text: &str, unknown_label: &str) -> Vec<ArtistGroup> {
        let needle = normalize(text);
        let unknown = normalize(unknown_label);
        self.artists
            .iter()
            .filter(|g| {
                let shown = if g.name.is_empty() { &unknown } else { &g.name };
                shown.contains(&needle)
            })
            .map(|g| g.info.clone())
            .collect()
    }

    pub fn folders(&self, text: &str) -> Vec<FolderGroup> {
        let needle = normalize(text);
        self.folders
            .iter()
            .filter(|g| g.name.contains(&needle) || g.path.contains(&needle))
            .map(|g| g.info.clone())
            .collect()
    }

    pub fn artist_songs(&self, key: &str) -> Vec<i64> {
        self.artists
            .iter()
            .find(|g| g.info.key == key)
            .map(|g| g.songs.clone())
            .unwrap_or_default()
    }

    pub fn folder_songs(&self, path: &str) -> Vec<i64> {
        self.folders
            .iter()
            .find(|g| g.info.path == path)
            .map(|g| g.songs.clone())
            .unwrap_or_default()
    }
}
