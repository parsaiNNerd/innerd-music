//! Artist, folder and album groups, built once per library.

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

#[derive(Clone, Debug, uniffi::Record)]
pub struct AlbumGroup {
    /// Identifies album and artist together; empty for songs without an album.
    pub key: String,
    /// As tagged; empty for songs without an album.
    pub name: String,
    /// As tagged; empty without an artist, and for the songs without an album.
    pub artist: String,
    pub song_count: u32,
    /// The first song of the album, for its cover.
    pub song_id: i64,
}

/// MediaStore names the parent folder as the album of an untagged file. Only the
/// standard folders are treated that way, since other folders are often real albums.
fn has_no_album(song: &Song, album: &str) -> bool {
    const STANDARD: [&str; 9] = [
        "Music",
        "Download",
        "Downloads",
        "Ringtones",
        "Notifications",
        "Alarms",
        "Podcasts",
        "Audiobooks",
        "Recordings",
    ];
    if album.is_empty() || album == "<unknown>" {
        return true;
    }
    let tagged = song.album.trim();
    let path = song.folder_path.as_str();
    // The root of the main storage is the directory "0".
    if path.is_empty() {
        return tagged == "0";
    }
    let (parent, last) = path.rsplit_once('/').unwrap_or(("", path));
    // At the top of the main storage, or of a card.
    tagged == last && !parent.contains('/') && STANDARD.contains(&last)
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
    albums: Vec<Group<AlbumGroup>>,
}

impl Groups {
    /// `songs` come in title order, each with its normalized artist and album.
    pub fn build<'a>(songs: impl Iterator<Item = (&'a Song, &'a str, &'a str)>) -> Self {
        let mut artists: Vec<Group<ArtistGroup>> = Vec::new();
        let mut folders: Vec<Group<FolderGroup>> = Vec::new();
        let mut artist_at: HashMap<&str, usize> = HashMap::new();
        let mut folder_at: HashMap<&str, usize> = HashMap::new();

        let mut albums: Vec<Group<AlbumGroup>> = Vec::new();
        let mut album_at: HashMap<(&str, &str), usize> = HashMap::new();
        // The songs of each album in title order, with their place on the album.
        let mut tracks: Vec<Vec<(u32, i64)>> = Vec::new();

        for (song, artist, album) in songs {
            let unknown = has_no_album(song, album);
            // All songs without an album are one group, whoever the artist is.
            let identity = if unknown { ("", "") } else { (album, artist) };
            let at = *album_at.entry(identity).or_insert_with(|| {
                let shown_artist = if identity.1.is_empty() {
                    String::new()
                } else {
                    song.artist.trim().to_owned()
                };
                albums.push(Group {
                    info: AlbumGroup {
                        key: if unknown {
                            String::new()
                        } else {
                            format!("{album}\u{1}{artist}")
                        },
                        name: if unknown {
                            String::new()
                        } else {
                            song.album.trim().to_owned()
                        },
                        artist: shown_artist,
                        song_count: 0,
                        song_id: song.id,
                    },
                    name: identity.0.to_owned(),
                    // Albums have no path; this holds the artist.
                    path: identity.1.to_owned(),
                    songs: Vec::new(),
                });
                tracks.push(Vec::new());
                albums.len() - 1
            });
            tracks[at].push((song.track, song.id));
            albums[at].info.song_count += 1;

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

        for (album, mut songs) in albums.iter_mut().zip(tracks) {
            // By disc and track (MediaStore stores disc * 1000 + track). Songs without
            // a number follow; the stable sort keeps their title order.
            songs.sort_by_key(|&(track, _)| {
                (track % 1000 == 0, (track / 1000).max(1), track % 1000)
            });
            album.info.song_id = songs[0].1;
            album.songs = songs.into_iter().map(|(_, id)| id).collect();
        }
        albums.sort_by_cached_key(|g| {
            (
                g.name.is_empty(),
                sort_key(&g.name),
                sort_key(&g.path),
                g.info.key.clone(),
            )
        });

        Self {
            artists,
            folders,
            albums,
        }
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

    pub fn albums(&self, text: &str, unknown_label: &str) -> Vec<AlbumGroup> {
        let needle = normalize(text);
        let unknown = normalize(unknown_label);
        self.albums
            .iter()
            .filter(|g| {
                let name = if g.name.is_empty() { &unknown } else { &g.name };
                // The Unknown album has no artist of its own to match.
                let artist = if g.path.is_empty() && !g.name.is_empty() {
                    &unknown
                } else {
                    &g.path
                };
                name.contains(&needle) || artist.contains(&needle)
            })
            .map(|g| g.info.clone())
            .collect()
    }

    pub fn album_songs(&self, key: &str) -> Vec<i64> {
        self.albums
            .iter()
            .find(|g| g.info.key == key)
            .map(|g| g.songs.clone())
            .unwrap_or_default()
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
