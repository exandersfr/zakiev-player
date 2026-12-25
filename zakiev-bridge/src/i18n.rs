use std::sync::atomic::{AtomicU8, Ordering};
use std::sync::OnceLock;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Lang {
    Fr,
    En,
    Es,
    Pt,
    De,
    It,
}

static SYSTEM_LANG: OnceLock<Lang> = OnceLock::new();
/// 0 = Auto (system), 1 = Fr, 2 = En, 3 = Es, 4 = Pt, 5 = De, 6 = It
static OVERRIDE_LANG: AtomicU8 = AtomicU8::new(0);

pub fn normalize_ui_language(raw: &str) -> &'static str {
    let trimmed = raw.trim().to_ascii_lowercase();
    let prefix = trimmed.split(['_', '-']).next().unwrap_or("");
    match prefix {
        "fr" => "fr",
        "en" => "en",
        "es" => "es",
        "pt" => "pt",
        "de" => "de",
        "it" => "it",
        _ => "auto",
    }
}

fn code_to_override_u8(raw: &str) -> u8 {
    match normalize_ui_language(raw) {
        "fr" => 1,
        "en" => 2,
        "es" => 3,
        "pt" => 4,
        "de" => 5,
        "it" => 6,
        _ => 0,
    }
}

fn resolve_lang(override_val: u8, system_lang: Lang) -> Lang {
    match override_val {
        1 => Lang::Fr,
        2 => Lang::En,
        3 => Lang::Es,
        4 => Lang::Pt,
        5 => Lang::De,
        6 => Lang::It,
        _ => system_lang,
    }
}

pub fn set_override_code(raw: &str) {
    OVERRIDE_LANG.store(code_to_override_u8(raw), Ordering::Release);
}

pub fn lang() -> Lang {
    let sys = *SYSTEM_LANG.get_or_init(detect_system_lang);
    resolve_lang(OVERRIDE_LANG.load(Ordering::Acquire), sys)
}

#[allow(dead_code)]
pub fn is_fr() -> bool {
    lang() == Lang::Fr
}

pub fn code() -> &'static str {
    code_for(lang())
}

pub fn code_for(l: Lang) -> &'static str {
    match l {
        Lang::Fr => "fr",
        Lang::En => "en",
        Lang::Es => "es",
        Lang::Pt => "pt",
        Lang::De => "de",
        Lang::It => "it",
    }
}

pub fn tmdb_language() -> &'static str {
    tmdb_language_for(lang())
}

pub fn tmdb_language_for(l: Lang) -> &'static str {
    match l {
        Lang::Fr => "fr-FR",
        Lang::En => "en-US",
        Lang::Es => "es-ES",
        Lang::Pt => "pt-BR",
        Lang::De => "de-DE",
        Lang::It => "it-IT",
    }
}

pub fn slang_default() -> &'static str {
    match lang() {
        Lang::Fr => "fr,fre,fra,en,eng",
        Lang::Es => "es,spa,en,eng",
        Lang::Pt => "pt,por,en,eng",
        Lang::De => "de,deu,ger,en,eng",
        Lang::It => "it,ita,en,eng",
        Lang::En => "en,eng,fr,fre,fra",
    }
}

pub fn alang_default() -> &'static str {
    match lang() {
        Lang::Fr => "fr,fre,fra,en,eng,jpn,ja",
        Lang::Es => "es,spa,en,eng,jpn,ja",
        Lang::Pt => "pt,por,en,eng,jpn,ja",
        Lang::De => "de,deu,ger,en,eng,jpn,ja",
        Lang::It => "it,ita,en,eng,jpn,ja",
        Lang::En => "en,eng,fr,fre,fra,jpn,ja",
    }
}

pub fn pick6_for<'a>(
    l: Lang,
    fr: &'a str,
    en: &'a str,
    es: &'a str,
    pt: &'a str,
    de: &'a str,
    it: &'a str,
) -> &'a str {
    match l {
        Lang::Fr => fr,
        Lang::En => en,
        Lang::Es => es,
        Lang::Pt => pt,
        Lang::De => de,
        Lang::It => it,
    }
}

pub fn pick6<'a>(
    fr: &'a str,
    en: &'a str,
    es: &'a str,
    pt: &'a str,
    de: &'a str,
    it: &'a str,
) -> &'a str {
    pick6_for(lang(), fr, en, es, pt, de, it)
}

#[allow(dead_code)]
pub fn pick<'a>(fr: &'a str, en: &'a str) -> &'a str {
    if is_fr() {
        fr
    } else {
        en
    }
}

#[cfg(windows)]
fn detect_system_lang() -> Lang {
    #[link(name = "kernel32")]
    extern "system" {
        fn GetUserDefaultUILanguage() -> u16;
    }
    let lang_id = unsafe { GetUserDefaultUILanguage() };
    detect_lang_from_win32_langid(lang_id)
}

#[cfg(not(windows))]
fn detect_system_lang() -> Lang {
    for var in ["LC_ALL", "LC_MESSAGES", "LANG"] {
        if let Ok(val) = std::env::var(var) {
            if !val.trim().is_empty() {
                return detect_lang_from_locale_str(&val);
            }
        }
    }
    Lang::En
}

pub fn detect_lang_from_win32_langid(lang_id: u16) -> Lang {
    // Win32 PRIMARYLANGID = lang_id & 0x03FF
    match lang_id & 0x03FF {
        0x000C => Lang::Fr, // LANG_FRENCH (fr-FR, fr-BE, fr-CA, fr-CH...)
        0x000A => Lang::Es, // LANG_SPANISH (es-ES, es-MX, es-AR...)
        0x0016 => Lang::Pt, // LANG_PORTUGUESE (pt-BR, pt-PT)
        0x0007 => Lang::De, // LANG_GERMAN (de-DE, de-AT, de-CH)
        0x0010 => Lang::It, // LANG_ITALIAN (it-IT, it-CH)
        _ => Lang::En,
    }
}

#[allow(dead_code)]
pub fn detect_lang_from_locale_str(raw: &str) -> Lang {
    let trimmed = raw.trim().to_ascii_lowercase();
    let prefix = trimmed.split(['_', '-', '.']).next().unwrap_or("");
    match prefix {
        "fr" => Lang::Fr,
        "es" => Lang::Es,
        "pt" => Lang::Pt,
        "de" => Lang::De,
        "it" => Lang::It,
        _ => Lang::En,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_supported_win32_langids() {
        assert_eq!(detect_lang_from_win32_langid(0x040C), Lang::Fr); // fr-FR
        assert_eq!(detect_lang_from_win32_langid(0x0C0C), Lang::Fr); // fr-CA
        assert_eq!(detect_lang_from_win32_langid(0x080C), Lang::Fr); // fr-BE
        assert_eq!(detect_lang_from_win32_langid(0x0C0A), Lang::Es); // es-ES
        assert_eq!(detect_lang_from_win32_langid(0x080A), Lang::Es); // es-MX
        assert_eq!(detect_lang_from_win32_langid(0x0416), Lang::Pt); // pt-BR
        assert_eq!(detect_lang_from_win32_langid(0x0816), Lang::Pt); // pt-PT
        assert_eq!(detect_lang_from_win32_langid(0x0407), Lang::De); // de-DE
        assert_eq!(detect_lang_from_win32_langid(0x0410), Lang::It); // it-IT
        assert_eq!(detect_lang_from_win32_langid(0x0409), Lang::En); // en-US
        assert_eq!(detect_lang_from_win32_langid(0x0809), Lang::En); // en-GB
        assert_eq!(detect_lang_from_win32_langid(0x0411), Lang::En); // ja-JP -> EN fallback
    }

    #[test]
    fn detects_locale_strings() {
        assert_eq!(detect_lang_from_locale_str("fr_FR.UTF-8"), Lang::Fr);
        assert_eq!(detect_lang_from_locale_str("fr-CA"), Lang::Fr);
        assert_eq!(detect_lang_from_locale_str("es_ES.UTF-8"), Lang::Es);
        assert_eq!(detect_lang_from_locale_str("pt-BR"), Lang::Pt);
        assert_eq!(detect_lang_from_locale_str("de_DE.UTF-8"), Lang::De);
        assert_eq!(detect_lang_from_locale_str("it_IT"), Lang::It);
        assert_eq!(detect_lang_from_locale_str("en_US.UTF-8"), Lang::En);
        assert_eq!(detect_lang_from_locale_str("C"), Lang::En);
    }

    #[test]
    fn resolves_manual_ui_language_override_and_pick6() {
        assert_eq!(normalize_ui_language("auto"), "auto");
        assert_eq!(normalize_ui_language("FR-fr"), "fr");
        assert_eq!(normalize_ui_language("es"), "es");
        assert_eq!(normalize_ui_language("pt-BR"), "pt");
        assert_eq!(normalize_ui_language("de"), "de");
        assert_eq!(normalize_ui_language("it"), "it");
        assert_eq!(normalize_ui_language("unknown"), "auto");

        assert_eq!(resolve_lang(0, Lang::Fr), Lang::Fr);
        assert_eq!(resolve_lang(code_to_override_u8("de"), Lang::Fr), Lang::De);
        assert_eq!(tmdb_language_for(Lang::Pt), "pt-BR");
        assert_eq!(tmdb_language_for(Lang::Es), "es-ES");
        assert_eq!(
            pick6_for(Lang::It, "fr", "en", "es", "pt", "de", "it"),
            "it"
        );
    }
}
