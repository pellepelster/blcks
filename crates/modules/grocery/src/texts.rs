//! What users read, in their language. The codes never change, because clients can use them.

/// The languages that users can choose.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Language {
    #[default]
    English,
    German,
}

impl Language {
    /// The most preferred one of the header `Accept-Language` that is known, or else English.
    pub fn of(accept_language: &str) -> Self {
        let mut best = (Self::default(), 0.0);
        for range in accept_language.split(',') {
            let mut parts = range.split(';');
            let tag = parts.next().unwrap_or_default().trim();
            let language = match tag.split('-').next() {
                Some(tag) if tag.eq_ignore_ascii_case("en") => Self::English,
                Some(tag) if tag.eq_ignore_ascii_case("de") => Self::German,
                _ => continue,
            };
            let weight = parts.find_map(|part| part.trim().strip_prefix("q="));
            let weight = weight.map_or(Ok(1.0), str::parse);
            // The first one of those with the same weight is preferred.
            if let Ok(weight) = weight
                && weight > best.1
            {
                best = (language, weight);
            }
        }
        best.0
    }
}

/// A message, in all languages.
#[derive(Debug, PartialEq, Eq)]
pub struct Text {
    pub code: &'static str,
    english: &'static str,
    german: &'static str,
}

impl Text {
    pub fn in_language(&self, language: Language) -> &'static str {
        match language {
            Language::English => self.english,
            Language::German => self.german,
        }
    }
}

macro_rules! texts {
    ($($name:ident = $code:literal, $english:literal, $german:literal;)*) => {
        $(pub static $name: Text = Text { code: $code, english: $english, german: $german };)*

        #[cfg(test)]
        pub(crate) static ALL: &[&Text] = &[$(&$name),*];
    };
}

texts! {
    MALFORMED_REQUEST = "backend.api.malformed_request",
        "The request is malformed.",
        "Die Anfrage ist fehlerhaft.";
    TOO_LARGE_REQUEST = "backend.api.too_large_request",
        "The request is too large.",
        "Die Anfrage ist zu groß.";
    UNEXPECTED_ERROR = "backend.api.unexpected_error",
        "Something went wrong, the request could not be answered.",
        "Etwas ist schiefgegangen, die Anfrage konnte nicht beantwortet werden.";
    INVALID_OFFSET = "backend.api.invalid_offset",
        "offset must be a number of at least 0.",
        "offset muss eine Zahl von mindestens 0 sein.";
    INVALID_LIMIT = "backend.api.invalid_limit",
        "limit must be a number from 1 to 100.",
        "limit muss eine Zahl von 1 bis 100 sein.";
    NOT_FOUND = "backend.api.not_found",
        "This does not exist, or you cannot see it.",
        "Das gibt es nicht, oder du kannst es nicht sehen.";
    UNAVAILABLE = "backend.api.unavailable",
        "This is not available right now, please try again later.",
        "Das ist gerade nicht verfügbar, bitte versuche es später erneut.";
    TOO_LARGE_PHOTO = "backend.files.too_large",
        "A photo must have at most 10 MB.",
        "Ein Foto darf höchstens 10 MB groß sein.";
    NO_ROOM = "backend.files.no_room",
        "There is no room for more photos.",
        "Es ist kein Platz für weitere Fotos.";
    NO_ROOM_ON_LISTS = "grocery.no_room",
        "There is no room for more.",
        "Es ist kein Platz mehr.";
    UNSUPPORTED_TYPE = "backend.files.unsupported_type",
        "Only images (JPEG, PNG, GIF, WebP) can be stored.",
        "Gespeichert werden nur Bilder (JPEG, PNG, GIF, WebP).";
    IMAGE_TOO_LARGE = "backend.files.image_too_large",
        "An image must have at most 2048 pixels on its longer side.",
        "Die längere Seite eines Bildes darf höchstens 2048 Pixel haben.";
    NOT_A_PHOTO = "grocery.not_a_photo",
        "There is no such photo, or you cannot see it.",
        "Dieses Foto gibt es nicht, oder du kannst es nicht sehen.";
    AI_OFF = "backend.files.ai_off",
        "The AI functions are turned off.",
        "Die KI-Funktionen sind ausgeschaltet.";
    AI_OFF_FOR_USER = "grocery.ai_off_for_user",
        "Turn on the AI in your settings first.",
        "Schalte zuerst die KI in deinen Einstellungen ein.";
    NO_API_KEY = "backend.files.no_api_key",
        "There is no API key for OpenRouter in the settings.",
        "In den Einstellungen fehlt der API-Schlüssel für OpenRouter.";
    TOO_MANY_DISCOVERIES = "grocery.too_many_discoveries",
        "Too many photos were recognized, please try again later.",
        "Es wurden zu viele Fotos erkannt, bitte versuche es später erneut.";
    DISCOVERY_FAILED = "grocery.discovery_failed",
        "The items in the photo could not be recognized, please try again later.",
        "Die Artikel auf dem Foto konnten nicht erkannt werden, bitte versuche es später erneut.";
    INVALID_ICON = "grocery.invalid_icon",
        "An icon must be one emoji.",
        "Ein Icon muss ein Emoji sein.";
    INVALID_LIST_NAME = "grocery.invalid_list_name",
        "A list name must have 1 to 64 characters and no control characters.",
        "Ein Listenname muss 1 bis 64 Zeichen lang sein und darf keine Steuerzeichen enthalten.";
    INVALID_ITEM_NAME = "grocery.invalid_item_name",
        "An item name must have 1 to 128 characters and no control characters.",
        "Ein Artikelname muss 1 bis 128 Zeichen lang sein und darf keine Steuerzeichen enthalten.";
    INVALID_AMOUNT = "grocery.invalid_amount",
        "An amount must be a positive number up to 9999999.999 with at most 3 decimal places.",
        "Eine Anzahl muss eine positive Zahl bis 9999999.999 mit höchstens 3 Nachkommastellen sein.";
    INVALID_UNIT = "grocery.invalid_unit",
        "A unit must have at most 16 characters and no control characters.",
        "Eine Einheit darf höchstens 16 Zeichen lang sein und keine Steuerzeichen enthalten.";
    UNIT_WITHOUT_AMOUNT = "grocery.unit_without_amount",
        "A unit needs an amount.",
        "Eine Einheit braucht eine Anzahl.";
    UNKNOWN_CATEGORY = "grocery.unknown_category",
        "There is no such category on the list.",
        "Diese Kategorie gibt es auf der Liste nicht.";
    INVALID_CATEGORY_NAME = "grocery.invalid_category_name",
        "A category name must have 1 to 32 characters and no control characters.",
        "Ein Kategoriename muss 1 bis 32 Zeichen lang sein und darf keine Steuerzeichen enthalten.";
    CATEGORY_EXISTS = "grocery.category_exists",
        "A category with this name already exists.",
        "Eine Kategorie mit diesem Namen gibt es schon.";
    TOO_MANY_LISTS = "grocery.too_many_lists",
        "You can have at most 100 lists.",
        "Du kannst höchstens 100 Listen haben.";
    TOO_MANY_ITEMS = "grocery.too_many_items",
        "A list can have at most 1000 items to buy.",
        "Eine Liste kann höchstens 1000 Artikel zum Einkaufen haben.";
    TOO_MANY_CATEGORIES = "grocery.too_many_categories",
        "A list can have at most 30 categories.",
        "Eine Liste kann höchstens 30 Kategorien haben.";
    INVALID_CATEGORY_ORDER = "grocery.invalid_category_order",
        "The order must name every category of the list exactly once.",
        "Die Reihenfolge muss jede Kategorie der Liste genau einmal enthalten.";
    LIST_EXISTS = "grocery.list_exists",
        "A list with this name already exists.",
        "Eine Liste mit diesem Namen gibt es schon.";
    OWNER_EXISTS = "grocery.owner_exists",
        "The owner of this list still exists, or was deleted less than an hour ago.",
        "Den Besitzer dieser Liste gibt es noch, oder er wurde vor weniger als einer Stunde gelöscht.";
    OWNER_HAS_LIST = "grocery.owner_has_list",
        "This user already has a list with this name.",
        "Dieser Benutzer hat schon eine Liste mit diesem Namen.";
    UNKNOWN_USER = "grocery.unknown_user",
        "There is no user with this email address.",
        "Es gibt keinen Benutzer mit dieser E-Mail-Adresse.";
    UNKNOWN_LIST = "grocery.unknown_list",
        "There is no such list, or you cannot see it.",
        "Diese Liste gibt es nicht, oder du kannst sie nicht sehen.";
    ONLY_OWNER_SHARES = "grocery.only_owner_shares",
        "Only the owner of a list can rename, share or unshare it.",
        "Nur der Besitzer einer Liste kann sie umbenennen, teilen oder das Teilen beenden.";
}

/// The name of the first list of a user (LIST-1).
pub(crate) fn first_list(language: Language) -> &'static str {
    match language {
        Language::English => "My Groceries",
        Language::German => "Meine Einkäufe",
    }
}

/// The names and icons of the categories that a new list starts with (GROCERY-5).
pub(crate) fn default_categories(
    language: Language,
) -> impl Iterator<Item = (&'static str, &'static str)> {
    const CATEGORIES: [(&str, &str, &str); 9] = [
        ("Fruit & vegetables", "Obst & Gemüse", "🥦"),
        ("Bakery", "Backwaren", "🥖"),
        ("Dairy & eggs", "Milchprodukte & Eier", "🧀"),
        ("Meat & fish", "Fleisch & Fisch", "🥩"),
        ("Pantry", "Vorräte", "🥫"),
        ("Frozen", "Tiefkühlkost", "🧊"),
        ("Drinks", "Getränke", "🥤"),
        ("Household", "Haushalt", "🧻"),
        ("Other", "Sonstiges", "🛒"),
    ];
    CATEGORIES
        .into_iter()
        .map(move |(english, german, icon)| match language {
            Language::English => (english, icon),
            Language::German => (german, icon),
        })
}

#[cfg(test)]
mod tests {
    use std::collections::BTreeSet;

    use super::*;
    use crate::values;

    #[test]
    fn finds_the_preferred_language() {
        use Language::{English, German};
        for (header, expected) in [
            ("", English),
            ("de", German),
            ("DE-ch", German),
            ("fr, de;q=0.5", German),
            ("en, de", English),
            ("de, en", German),
            ("de;q=0.4, en;q=0.6", English),
            ("en;q=0.4,de; q=0.6", German),
            // 0 means that it is not wanted.
            ("de;q=0", English),
            ("de;q=x", English),
            ("den, *", English),
        ] {
            assert_eq!(Language::of(header), expected, "{header}");
        }
    }

    #[test]
    fn texts_are_complete_and_name_the_limits() {
        let codes: BTreeSet<_> = ALL.iter().map(|text| text.code).collect();
        assert_eq!(codes.len(), ALL.len());
        for text in ALL {
            assert!(!text.english.is_empty() && !text.german.is_empty());
            assert_ne!(text.english, text.german);
        }
        for (text, limit) in [
            (&INVALID_LIST_NAME, values::MAX_LIST_NAME as f64),
            (&INVALID_ITEM_NAME, values::MAX_ITEM_NAME as f64),
            (&INVALID_CATEGORY_NAME, values::MAX_CATEGORY_NAME as f64),
            (&INVALID_UNIT, values::MAX_UNIT as f64),
            (&INVALID_AMOUNT, values::MAX_AMOUNT as f64 / 1000.0),
            (&TOO_MANY_LISTS, values::MAX_LISTS as f64),
            (&TOO_MANY_ITEMS, values::MAX_ITEMS as f64),
            (&TOO_MANY_CATEGORIES, values::MAX_CATEGORIES as f64),
            (&INVALID_LIMIT, crate::MAX_LIMIT as f64),
            (
                &TOO_LARGE_PHOTO,
                (crate::MAX_PHOTO_SIZE / 1024 / 1024) as f64,
            ),
            (&IMAGE_TOO_LARGE, crate::images::MAX_IMAGE_SIZE as f64),
        ] {
            for language in [Language::English, Language::German] {
                let text = text.in_language(language);
                let mut words = text.trim_end_matches('.').split(' ');
                assert!(words.any(|word| word == limit.to_string()), "{text}");
            }
        }
    }
}
