//! Text normalization for search and sorting (Latin, Persian and Arabic).

/// Lowercases and unifies Persian/Arabic spelling variants. Diacritics, tatweel,
/// joiners and direction marks are removed, and runs of whitespace collapse.
pub fn normalize(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut pending_space = false;
    for c in text.chars() {
        if is_ignored(c) {
            continue;
        }
        if c.is_whitespace() {
            pending_space = !out.is_empty();
            continue;
        }
        if pending_space {
            out.push(' ');
            pending_space = false;
        }
        match c {
            'ي' | 'ى' | 'ئ' => out.push('ی'),
            'ك' => out.push('ک'),
            'ة' | 'ۀ' | 'ە' => out.push('ه'),
            'أ' | 'إ' | 'آ' | 'ٱ' => out.push('ا'),
            'ؤ' => out.push('و'),
            '۰'..='۹' => out.push(ascii_digit(c, '۰')),
            '٠'..='٩' => out.push(ascii_digit(c, '٠')),
            _ => out.extend(c.to_lowercase()),
        }
    }
    out
}

/// Key that orders normalized text in Persian alphabet order. Plain code point
/// order would put پ چ ژ گ after all the Arabic letters.
pub fn sort_key(normalized: &str) -> String {
    const ALPHABET: &str = "ءابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهی";
    normalized
        .chars()
        .map(|c| match ALPHABET.chars().position(|letter| letter == c) {
            // Positions in the Arabic block keep the letters between other scripts.
            Some(rank) => char::from_u32(0x0621 + rank as u32).unwrap_or(c),
            None => c,
        })
        .collect()
}

fn ascii_digit(c: char, zero: char) -> char {
    char::from(b'0' + (c as u32 - zero as u32) as u8)
}

fn is_ignored(c: char) -> bool {
    matches!(
        c,
        '\u{0300}'..='\u{036F}'     // combining Latin accents
            | '\u{0610}'..='\u{061A}'
            | '\u{064B}'..='\u{065F}' // harakat and combining hamza
            | '\u{0670}'
            | '\u{06D6}'..='\u{06DC}'
            | '\u{06DF}'..='\u{06E4}'
            | '\u{06E7}'..='\u{06E8}'
            | '\u{06EA}'..='\u{06ED}'
            | '\u{0640}'              // tatweel
            | '\u{200B}'..='\u{200F}' // zero-width space, ZWNJ, ZWJ, marks
            | '\u{202A}'..='\u{202E}'
            | '\u{2066}'..='\u{2069}'
            | '\u{FEFF}'
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn lowercases_and_collapses_spaces() {
        assert_eq!(normalize("  Hello \t WORLD "), "hello world");
    }

    #[test]
    fn unifies_letter_variants() {
        assert_eq!(normalize("علي كريمي"), normalize("علی کریمی"));
        assert_eq!(normalize("آسمان"), "اسمان");
        assert_eq!(normalize("خانۀ"), "خانه");
        assert_eq!(normalize("مؤمن"), "مومن");
    }

    #[test]
    fn removes_diacritics_tatweel_and_zwnj() {
        assert_eq!(normalize("مُحَمَّد"), "محمد");
        assert_eq!(normalize("ســلام"), "سلام");
        assert_eq!(normalize("می\u{200C}روم"), "میروم");
    }

    #[test]
    fn converts_digits() {
        assert_eq!(normalize("۱۲۳ ٤٥"), "123 45");
    }

    #[test]
    fn sorts_persian_letters_in_persian_order() {
        let mut words = ["تار", "پدر", "گل", "ل", "ب", "ژاله", "س"];
        words.sort_by_key(|w| sort_key(&normalize(w)));
        assert_eq!(words, ["ب", "پدر", "تار", "ژاله", "س", "گل", "ل"]);
    }
}
