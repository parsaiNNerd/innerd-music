//! Cleaning, LRC timestamps and text direction.

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct LyricLine {
    /// When the line starts; 0 in plain lyrics.
    pub time_ms: i64,
    pub text: String,
    /// The first letter is right-to-left (Persian, Arabic, Hebrew).
    pub rtl: bool,
}

#[derive(Clone, Debug, PartialEq, Eq, uniffi::Record)]
pub struct Lyrics {
    pub synced: bool,
    pub lines: Vec<LyricLine>,
}

fn line(time_ms: i64, text: String) -> LyricLine {
    let rtl = is_rtl(&text);
    LyricLine { time_ms, text, rtl }
}

fn is_rtl(text: &str) -> bool {
    text.chars()
        .find(|c| c.is_alphabetic())
        .is_some_and(|c| matches!(c, '\u{0590}'..='\u{08FF}' | '\u{FB1D}'..='\u{FDFF}' | '\u{FE70}'..='\u{FEFF}'))
}

/// Removes control characters and outer spaces. Joiners (ZWNJ) stay.
fn clean(text: &str) -> String {
    text.chars()
        .filter(|&c| c == '\t' || (!c.is_control() && c != '\u{FEFF}'))
        .collect::<String>()
        .trim()
        .to_owned()
}

fn split_lines(text: &str) -> impl Iterator<Item = String> {
    text.replace("\r\n", "\n")
        .replace('\r', "\n")
        .split('\n')
        .map(clean)
        .collect::<Vec<_>>()
        .into_iter()
}

/// Sorts by time, keeping the order of lines that share one. Blank lines are
/// kept as pauses, except at the end.
pub(super) fn timed(mut entries: Vec<(i64, String)>) -> Option<Lyrics> {
    entries.sort_by_key(|e| e.0);
    let mut lines: Vec<LyricLine> = entries
        .into_iter()
        .map(|(time, text)| line(time.max(0), clean(&text)))
        .collect();
    while lines.last().is_some_and(|l| l.text.is_empty()) {
        lines.pop();
    }
    (!lines.is_empty()).then_some(Lyrics {
        synced: true,
        lines,
    })
}

/// `mm:ss`, `mm:ss.x`, `mm:ss.xx` or `mm:ss.xxx` in milliseconds.
fn timestamp(tag: &str) -> Option<i64> {
    let digits = |s: &str| !s.is_empty() && s.len() <= 4 && s.bytes().all(|b| b.is_ascii_digit());
    let (minutes, rest) = tag.split_once(':')?;
    let (seconds, fraction) = rest.split_once(['.', ':']).unwrap_or((rest, "0"));
    if !digits(minutes) || !digits(seconds) || !digits(fraction) || fraction.len() > 3 {
        return None;
    }
    let scale = 10_i64.pow(3 - fraction.len() as u32);
    Some(
        minutes.parse::<i64>().ok()? * 60_000
            + seconds.parse::<i64>().ok()? * 1000
            + fraction.parse::<i64>().ok()? * scale,
    )
}

/// Removes the per-word `<mm:ss.xx>` marks of enhanced LRC.
fn without_word_times(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut rest = text;
    while let Some(open) = rest.find('<') {
        out.push_str(&rest[..open]);
        let after = &rest[open + 1..];
        match after.find('>') {
            Some(close) if timestamp(&after[..close]).is_some() => rest = &after[close + 1..],
            _ => {
                out.push('<');
                rest = after;
            }
        }
    }
    out.push_str(rest);
    out
}

/// Reads LRC when the text has timestamps, otherwise plain lines.
pub(super) fn from_text(raw: &str) -> Option<Lyrics> {
    let mut entries = Vec::new();
    let mut plain = Vec::new();
    let mut offset = 0;
    let mut time = 0;
    for text in split_lines(raw) {
        let mut rest = text.as_str();
        let mut times = Vec::new();
        let mut is_header = false;
        while let Some((tag, after)) = rest.strip_prefix('[').and_then(|r| r.split_once(']')) {
            if let Some(at) = timestamp(tag) {
                times.push(at);
            } else if let Some(value) = tag.strip_prefix("offset:") {
                offset = value
                    .trim()
                    .parse::<i64>()
                    .unwrap_or(0)
                    .clamp(-3_600_000, 3_600_000);
                is_header = true;
            } else if [
                "ar:", "ti:", "al:", "by:", "au:", "la:", "re:", "ve:", "length:",
            ]
            .iter()
            .any(|key| tag.starts_with(key))
            {
                is_header = true;
            } else {
                // Words in brackets, such as [Chorus], are part of the lyrics.
                break;
            }
            rest = after.trim_start();
        }
        if is_header && times.is_empty() && rest.is_empty() {
            continue;
        }
        let words = clean(&without_word_times(rest));
        if let Some(&last) = times.last() {
            time = last;
            entries.extend(times.iter().map(|&at| (at, words.clone())));
        } else if !words.is_empty() {
            // An unstamped line belongs with the line before it.
            entries.push((time, words.clone()));
        }
        plain.push((times.is_empty(), words));
    }

    let synced = plain.iter().any(|(unstamped, _)| !unstamped);
    if synced {
        // A positive offset shows the lyrics earlier.
        return timed(entries.into_iter().map(|(t, s)| (t - offset, s)).collect());
    }

    let mut lines: Vec<LyricLine> = Vec::new();
    for (_, text) in plain {
        // One blank line between verses is enough, and none at the start.
        if !text.is_empty() || lines.last().is_some_and(|l| !l.text.is_empty()) {
            lines.push(line(0, text));
        }
    }
    while lines.last().is_some_and(|l| l.text.is_empty()) {
        lines.pop();
    }
    (!lines.is_empty()).then_some(Lyrics {
        synced: false,
        lines,
    })
}
