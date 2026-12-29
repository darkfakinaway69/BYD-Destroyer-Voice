//! What a Piper voice's settings file (.onnx.json) says.
use crate::{bad, Res};
use serde_json::Value;
use std::collections::HashMap;

const START: i32 = '^' as i32;
const BLANK: i32 = '_' as i32;
const END: i32 = '$' as i32;

#[derive(Debug)]
pub struct Config {
    pub rate: u32,
    /// espeak-ng's name for the language and accent, e.g. "en-us".
    pub accent: String,
    /// The voice reads letters instead of sounds: no pronunciation step.
    pub letters: bool,
    /// Sound (one Unicode character) → its numbers in the model.
    ids: HashMap<i32, Vec<i64>>,
    pub noise: f32,
    pub length: f32,
    pub noise_w: f32,
    pub speakers: Vec<String>,
    pub language: String,
    pub country: String,
}

impl Config {
    pub fn parse(text: &str) -> Res<Config> {
        let Ok(o) = serde_json::from_str::<Value>(text.trim_start_matches('\u{feff}')) else { return bad("The settings file can't be read. Download the .onnx.json file again.") };
        let Some(map) = o["phoneme_id_map"].as_object() else { return bad("This isn't a Piper voice: its settings file has no list of sounds.") };
        let kind = o["phoneme_type"].as_str().unwrap_or("espeak").to_lowercase();
        if kind != "espeak" && kind != "text" { return bad(format!("This voice needs another kind of pronunciation (\"{kind}\"), which this app doesn't have.")) }
        let mut ids = HashMap::new();
        for (key, numbers) in map {
            let mut c = key.chars();
            let (Some(sound), None) = (c.next(), c.next()) else { continue };
            let Some(n) = numbers.as_array().and_then(|a| a.iter().map(Value::as_i64).collect::<Option<Vec<_>>>()) else { continue };
            ids.insert(sound as i32, n);
        }
        if !ids.contains_key(&START) || !ids.contains_key(&END) || ids.len() < 10 { return bad("This isn't a Piper voice: its list of sounds is incomplete.") }
        let word = |v: &Value| v.as_str().filter(|s| !s.trim().is_empty()).map(str::to_owned);
        let accent = word(&o["espeak"]["voice"]).unwrap_or_else(|| "en-us".into());
        let how = |name: &str, usual: f64| number(&o["inference"][name]).unwrap_or(usual) as f32;
        let count = number(&o["num_speakers"]).unwrap_or(1.0).clamp(1.0, 100_000.0) as usize;
        let mut speakers: Vec<String> = (1..=count).map(|i| format!("Speaker {i}")).collect();
        if let Some(m) = o["speaker_id_map"].as_object() {
            for (name, i) in m { if let Some(s) = number(i).filter(|i| *i >= 0.0).and_then(|i| speakers.get_mut(i as usize)) { *s = name.clone() } }
        }
        let (language, country) = locale(&word(&o["language"]["code"]).unwrap_or_else(|| accent.clone()));
        Ok(Config {
            rate: number(&o["audio"]["sample_rate"]).filter(|r| (8000.0..=48000.0).contains(r)).unwrap_or(22050.0) as u32,
            letters: kind == "text",
            noise: how("noise_scale", 0.667), length: how("length_scale", 1.0), noise_w: how("noise_w", 0.8),
            accent, ids, speakers, language, country,
        })
    }

    /// The sounds of one sentence as the model wants them: start, then every sound with a blank after it, then end.
    pub fn numbers(&self, sounds: &[i32]) -> Vec<i64> {
        let mut out = Vec::with_capacity(sounds.len() * 2 + 4);
        let mut put = |s: i32| self.ids.get(&s).map(|n| out.extend(n)).is_some();
        put(START);
        put(BLANK);
        for s in sounds { if put(*s) { put(BLANK); } }
        put(END);
        out
    }
}

/// Some files have their numbers as text.
fn number(v: &Value) -> Option<f64> { v.as_f64().or_else(|| v.as_str()?.trim().parse().ok()).filter(|n| n.is_finite()) }

/// "en_US", "en-gb-x-rp" or "de" as a language and a country that is always a real one (Android asks for its three-letter code).
pub fn locale(code: &str) -> (String, String) {
    let mut parts = code.split(['-', '_']);
    let language = parts.next().unwrap_or("").to_lowercase();
    let language = if language == "cmn" { "zh".into() } else { language };
    let real = |c: &str| Some(c.to_uppercase()).filter(|c| COUNTRIES.split(' ').any(|x| x == c));
    let country = parts.next().and_then(real)
        .or_else(|| MAIN.split(' ').find_map(|m| m.split_once(':').filter(|(l, _)| *l == language)).map(|(_, c)| c.into()))
        .or_else(|| real(&language)).unwrap_or_default();
    (language, country)
}

/// The country of a language named without one, where it isn't the same two letters.
const MAIN: &str = "en:US es:ES pt:BR zh:CN sv:SE da:DK cs:CZ uk:UA vi:VN el:GR fa:IR ar:JO ca:ES ka:GE kk:KZ ne:NP sr:RS sw:CD cy:GB hi:IN ml:IN te:IN sl:SI nb:NO no:NO lb:LU ko:KR ja:JP";
const COUNTRIES: &str = "AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN BO BQ BR BS BT BV BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT GU GW GY HK HM HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG UM US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW";

#[cfg(test)]
pub mod tests {
    use super::*;
    use crate::Fault;

    /// A settings file like the real ones.
    pub fn json(extra: &str, accent: &str) -> String {
        format!(r#"{{"audio":{{"sample_rate":22050}},"espeak":{{"voice":"{accent}"}},"inference":{{"noise_scale":0.667,"length_scale":1,"noise_w":0.8}},{extra}
            "phoneme_id_map":{{"_":[0],"^":[1],"$":[2]," ":[3],"a":[14],"b":[15],"c":[16],"d":[17],"e":[18],",":[8],".":[10]}}}}"#)
    }
    fn why(text: &str) -> String { match Config::parse(text) { Err(Fault::Voice(w)) => w, x => panic!("{x:?}") } }

    #[test] fn sounds_become_numbers_with_blanks_between() {
        let sounds: Vec<i32> = "a?b.".chars().map(|c| c as i32).collect();
        assert_eq!(vec![1, 0, 14, 0, 15, 0, 10, 0, 2], Config::parse(&json("", "en-us")).unwrap().numbers(&sounds));
    }

    #[test] fn languages() {
        for (code, l, c) in [("en-us", "en", "US"), ("en-gb-x-rp", "en", "GB"), ("de", "de", "DE"), ("es-419", "es", "ES"), ("cmn", "zh", "CN"), ("id_ID", "id", "ID"), ("sw", "sw", "CD"), ("xx", "xx", ""), ("", "", "")] {
            assert_eq!((l.to_string(), c.to_string()), locale(code), "{code}");
        }
        assert_eq!("SE", Config::parse(&json(r#""language":{"code":"sv_SE"},"#, "en-us")).unwrap().country);
    }

    #[test] fn speakers() {
        assert_eq!(vec!["anna", "Speaker 2", "carl"], Config::parse(&json(r#""num_speakers":3,"speaker_id_map":{"carl":2,"anna":0,"x":9},"#, "en-us")).unwrap().speakers);
    }

    #[test] fn other_files_are_explained() {
        assert!(why("<html>").contains("can't be read"));
        assert!(why(r#"{"model":1}"#).contains("isn't a Piper voice"));
        assert!(why("[1]").contains("isn't a Piper voice"));
        assert!(why(&json(r#""phoneme_type":"pinyin","#, "en-us")).contains("pinyin"));
    }

    #[test] fn odd_files_still_open() {
        let c = Config::parse(&format!("\u{feff}{}", json(r#""phoneme_type":null,"num_speakers":"2","#, ""))).unwrap();
        assert_eq!(("en-us", 2, false), (c.accent.as_str(), c.speakers.len(), c.letters));
    }
}
