//! Text on its way to the voice.
use unicode_normalization::UnicodeNormalization;

/// A sentence longer than this is cut at a comma or a space: the model's memory use grows with it.
pub const LONGEST: usize = 320;

/// What an app may put in a text that isn't meant to be said, and an end to the sentence: without one the voice stops in mid-air.
pub fn tidy(text: &str) -> String {
    let c: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len() + 1);
    let mut i = 0;
    while i < c.len() {
        if c[i] == '<' {
            // <speak>, <break time="1s"/>: up to 200 characters, without another < inside.
            let n = c[i + 1..].iter().take(201).position(|x| matches!(x, '<' | '>'));
            if let Some(n) = n { if n > 0 && c[i + 1 + n] == '>' { gap(&mut out); i += n + 2; continue } }
        }
        if c[i].is_whitespace() || matches!(c[i], '*' | '_' | '#' | '`' | '~' | '|') { gap(&mut out) } else { out.push(c[i]) }
        i += 1;
    }
    if out.ends_with(' ') { out.pop(); }
    if out.chars().last().is_some_and(|l| !".!?…。！？:;,".contains(l)) { out.push('.') }
    out
}
fn gap(out: &mut String) { if !out.is_empty() && !out.ends_with(' ') { out.push(' ') } }

pub fn anything_to_say(text: &str) -> bool { text.chars().any(char::is_alphanumeric) }

/// For voices that read letters instead of sounds.
pub fn letters(text: &str, language: &str) -> Vec<i32> {
    let turkish = matches!(language, "tr" | "az");
    let low: String = text.chars().flat_map(|c| match c {
        'I' if turkish => vec!['ı'],
        'İ' if turkish => vec!['i'],
        c => c.to_lowercase().collect(),
    }).collect();
    low.nfd().map(|c| c as i32).collect()
}

pub fn cut(mut sounds: &[i32]) -> Vec<Vec<i32>> {
    let mut out = Vec::new();
    while sounds.len() > LONGEST {
        let last = |of: &str| (LONGEST / 3..LONGEST).rev().find(|&i| of.chars().any(|c| c as i32 == sounds[i]));
        let at = last(",;:").or_else(|| last(" ")).unwrap_or(LONGEST - 1);
        out.push(sounds[..=at].to_vec());
        sounds = &sounds[at + 1..];
    }
    if !sounds.is_empty() { out.push(sounds.to_vec()) }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn text_is_tidied() {
        assert_eq!("Turn right.", tidy("  <speak>Turn **right**</speak> "));
        assert_eq!("Now?", tidy("Now?"));
        assert_eq!("", tidy(" ** "));
        assert_eq!("a <> b < c.", tidy("a <> b < c"));
        assert_eq!("3 < 5 and more.", tidy("3 < 5 and <b>more"));
        assert_eq!("Direkt nach links…", tidy("Direkt\n\nnach\u{a0}links…"));
    }

    #[test] fn long_sentences_are_cut_at_a_comma_or_space() {
        let s: Vec<i32> = format!("{}, {}", "abcd ".repeat(50), "abcd ".repeat(100)).chars().map(|c| c as i32).collect();
        let parts = cut(&s);
        assert!(parts.iter().all(|p| p.len() <= LONGEST));
        assert_eq!(s, parts.concat());
        assert_eq!((Some(&(',' as i32)), Some(&(' ' as i32))), (parts[0].last(), parts[1].last()));
        assert_eq!(vec![320, 320, 60], cut(&[97; 700]).iter().map(Vec::len).collect::<Vec<_>>());
        assert!(cut(&[]).is_empty());
    }

    #[test] fn letters_are_taken_apart() {
        assert_eq!("e\u{301}a".chars().map(|c| c as i32).collect::<Vec<_>>(), letters("ÉA", "fr"));
        assert_eq!(vec!['ı' as i32, 'i' as i32], letters("Iİ", "tr"));
        assert!(!anything_to_say("… !") && anything_to_say("7"));
    }
}
