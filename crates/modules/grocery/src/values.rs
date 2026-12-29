//! Checks what users enter, and brings it into the form in which it is stored.

use icu_properties::CodePointSetData;
use icu_properties::props::{ExtendedPictographic, RegionalIndicator};
use schemars::JsonSchema;
use serde::Deserialize;
use unicode_normalization::UnicodeNormalization;
use unicode_segmentation::UnicodeSegmentation;

use crate::GroceryError;
use crate::texts::{self, Text};

pub(crate) const MAX_LIST_NAME: usize = 64;
pub(crate) const MAX_ITEM_NAME: usize = 128;
pub(crate) const MAX_CATEGORY_NAME: usize = 32;
pub(crate) const MAX_UNIT: usize = 16;
pub(crate) const MAX_CATEGORIES: usize = 30;
/// That a user has themselves.
pub(crate) const MAX_LISTS: i64 = 100;
/// To buy on a list. The history has no limit, because old lists would stop working.
pub(crate) const MAX_ITEMS: i64 = 1000;
/// In thousandths.
pub(crate) const MAX_AMOUNT: i64 = 9_999_999_999;
/// Some emojis consist of many characters, e.g. a family.
const MAX_ICON: usize = 32;

#[derive(Clone, Debug, Default, PartialEq, Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
#[schemars(rename = "GroceryListRequest")]
pub struct ListValues {
    pub name: String,
    /// Whether everybody who can log in sees and changes the list.
    #[serde(default)]
    pub shared: bool,
    /// One emoji, missing or empty for none.
    #[serde(default)]
    pub icon: Option<String>,
}

/// Who gets the list of a deleted user (LIST-4).
#[derive(Clone, Debug, Default, PartialEq, Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
#[schemars(rename = "GroceryOwnerRequest")]
pub struct ListOwner {
    /// The email address of a user.
    pub owner: String,
}

#[derive(Clone, Debug, Default, PartialEq, Deserialize, JsonSchema)]
#[serde(deny_unknown_fields)]
#[schemars(rename = "GroceryCategoryRequest")]
pub struct CategoryValues {
    pub name: String,
    /// One emoji, missing or empty for none.
    #[serde(default)]
    pub icon: Option<String>,
}

#[derive(Clone, Debug, Default, PartialEq, Deserialize, JsonSchema)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
#[schemars(rename = "GroceryItemRequest")]
pub struct ItemValues {
    pub name: String,
    /// Positive, with at most 3 decimal places.
    #[serde(default)]
    pub amount: Option<f64>,
    /// Any text, only with an amount.
    #[serde(default)]
    pub unit: Option<String>,
    /// One of the categories of the list, missing for none.
    #[serde(default)]
    pub category_id: Option<i64>,
}

/// An item always names its list (LIST-1).
#[derive(Clone, Debug, Default, PartialEq, Deserialize, JsonSchema)]
#[serde(deny_unknown_fields, rename_all = "camelCase")]
#[schemars(rename = "GroceryNewItemRequest")]
pub struct NewItem {
    pub list_id: i64,
    pub name: String,
    /// Positive, with at most 3 decimal places.
    #[serde(default)]
    pub amount: Option<f64>,
    /// Any text, only with an amount.
    #[serde(default)]
    pub unit: Option<String>,
    /// One of the categories of the list. If it is missing, the item gets the one of the latest item with
    /// the same name on the list.
    #[serde(default)]
    pub category_id: Option<i64>,
}

pub(crate) struct CheckedItem {
    pub(crate) name: String,
    /// In thousandths.
    pub(crate) amount: Option<i64>,
    pub(crate) unit: Option<String>,
    pub(crate) category_id: Option<i64>,
}

impl ListValues {
    pub(crate) fn check(self) -> Result<Self, GroceryError> {
        let (name, icon, errors) = name_and_icon(
            &self.name,
            self.icon,
            MAX_LIST_NAME,
            &texts::INVALID_LIST_NAME,
        );
        let shared = self.shared;
        valid(errors, Self { name, shared, icon })
    }
}

impl CategoryValues {
    pub(crate) fn check(self) -> Result<Self, GroceryError> {
        let (max, error) = (MAX_CATEGORY_NAME, &texts::INVALID_CATEGORY_NAME);
        let (name, icon, errors) = name_and_icon(&self.name, self.icon, max, error);
        valid(errors, Self { name, icon })
    }
}

impl NewItem {
    pub(crate) fn values(self) -> (i64, ItemValues) {
        let values = ItemValues {
            name: self.name,
            amount: self.amount,
            unit: self.unit,
            category_id: self.category_id,
        };
        (self.list_id, values)
    }
}

impl ItemValues {
    /// Tells everything that is wrong at once.
    pub(crate) fn check(self) -> Result<CheckedItem, GroceryError> {
        let mut errors = Vec::new();
        let name = self.name.trim().to_string();
        if !is_name(&name, MAX_ITEM_NAME) {
            errors.push(&texts::INVALID_ITEM_NAME);
        }
        let amount = self.amount.map(thousandths);
        if amount == Some(None) {
            errors.push(&texts::INVALID_AMOUNT);
        }
        let unit = not_empty(self.unit);
        if let Some(unit) = &unit {
            if !is_name(unit, MAX_UNIT) {
                errors.push(&texts::INVALID_UNIT);
            }
            // GROCERY-6
            if amount.is_none() {
                errors.push(&texts::UNIT_WITHOUT_AMOUNT);
            }
        }
        let item = CheckedItem {
            name,
            amount: amount.flatten(),
            unit,
            category_id: self.category_id,
        };
        valid(errors, item)
    }
}

fn valid<T>(errors: Vec<&'static Text>, value: T) -> Result<T, GroceryError> {
    if errors.is_empty() {
        Ok(value)
    } else {
        Err(GroceryError::Invalid(errors))
    }
}

fn name_and_icon(
    name: &str,
    icon: Option<String>,
    max: usize,
    invalid_name: &'static Text,
) -> (String, Option<String>, Vec<&'static Text>) {
    let mut errors = Vec::new();
    let (name, icon) = (name.trim().to_string(), not_empty(icon));
    if !is_name(&name, max) {
        errors.push(invalid_name);
    }
    if icon.as_ref().is_some_and(|icon| !is_emoji(icon)) {
        errors.push(&texts::INVALID_ICON);
    }
    (name, icon, errors)
}

fn not_empty(text: Option<String>) -> Option<String> {
    let text = text?.trim().to_string();
    (!text.is_empty()).then_some(text)
}

fn is_name(text: &str, max: usize) -> bool {
    !text.is_empty() && length(text) <= max && !text.contains(char::is_control)
}

/// Counts like the clients, for which some characters count twice.
pub(crate) fn length(text: &str) -> usize {
    text.encode_utf16().count()
}

/// `None` if the amount is not allowed.
fn thousandths(amount: f64) -> Option<i64> {
    let rounded = (amount * 1000.0).round();
    // Different if there are more decimal places.
    let is_exact = rounded / 1000.0 == amount;
    let is_valid = is_exact && (1.0..=MAX_AMOUNT as f64).contains(&rounded);
    is_valid.then_some(rounded as i64)
}

/// Whether the text is a single emoji, e.g. also a flag or a key.
fn is_emoji(text: &str) -> bool {
    const KEYCAP: char = '\u{20E3}';
    let Some(first) = text.chars().next() else {
        return false;
    };
    length(text) <= MAX_ICON
        && text.graphemes(true).count() == 1
        && (CodePointSetData::new::<ExtendedPictographic>().contains(first)
            || CodePointSetData::new::<RegionalIndicator>().contains(first)
            || text.contains(KEYCAP))
}

/// Names with the same key are the same for users. Accents are a difference, but upper and lower case,
/// white space and the way a character is encoded are not.
pub(crate) fn name_key(name: &str) -> String {
    let name: String = name.nfkc().collect();
    let words: Vec<_> = name.split_whitespace().collect();
    words.join(" ").to_lowercase()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn errors<T>(result: Result<T, GroceryError>) -> Vec<&'static Text> {
        match result {
            Ok(_) => Vec::new(),
            Err(GroceryError::Invalid(errors)) => errors,
            Err(error) => panic!("{error}"),
        }
    }

    fn item(name: &str, amount: Option<f64>, unit: Option<&str>) -> ItemValues {
        ItemValues {
            name: name.to_string(),
            amount,
            unit: unit.map(str::to_string),
            category_id: None,
        }
    }

    #[test]
    fn grocery_6_tells_everything_that_is_wrong_with_an_item() {
        use texts::{INVALID_AMOUNT, INVALID_ITEM_NAME, INVALID_UNIT, UNIT_WITHOUT_AMOUNT};
        let wrong = item(" ", Some(0.0001), Some("l"));
        assert_eq!(errors(wrong.check()), [&INVALID_ITEM_NAME, &INVALID_AMOUNT]);
        let wrong = item("a\tb", None, Some("12345678901234567"));
        assert_eq!(
            errors(wrong.check()),
            [&INVALID_ITEM_NAME, &INVALID_UNIT, &UNIT_WITHOUT_AMOUNT]
        );
        assert_eq!(
            errors(item("a", Some(1.0), Some("a\nb")).check()),
            [&INVALID_UNIT]
        );
        for (length, is_valid) in [(128, true), (129, false)] {
            let checked = item(&"ä".repeat(length), None, None).check();
            assert_eq!(checked.is_ok(), is_valid);
        }

        let checked = item(" Milk ", Some(1.5), Some(" l ")).check().unwrap();
        assert_eq!((&*checked.name, checked.amount), ("Milk", Some(1500)));
        assert_eq!(checked.unit.as_deref(), Some("l"));
        // An empty unit is none, so it needs no amount.
        let checked = item("Milk", None, Some(" ")).check().unwrap();
        assert_eq!((checked.amount, checked.unit), (None, None));
    }

    #[test]
    fn grocery_6_amounts_are_exact() {
        for (amount, expected) in [
            (0.001, Some(1)),
            (0.1, Some(100)),
            (1.005, Some(1005)),
            (0.29, Some(290)),
            (4.35, Some(4350)),
            (9_999_999.999, Some(MAX_AMOUNT)),
            (0.0, None),
            (-1.0, None),
            (0.0001, None),
            (1.0005, None),
            (1e-300, None),
            (10_000_000.0, None),
            (1e300, None),
            (f64::NAN, None),
            (f64::INFINITY, None),
        ] {
            assert_eq!(thousandths(amount), expected, "{amount}");
        }
        for thousandth in (1..MAX_AMOUNT).step_by(7_654_321) {
            assert_eq!(thousandths(thousandth as f64 / 1000.0), Some(thousandth));
        }
    }

    #[test]
    fn an_icon_is_one_emoji() {
        for icon in ["🇩🇪", "1️⃣", "👨‍👩‍👧‍👦", "👍🏽", "🛒", "❤️"]
        {
            assert!(is_emoji(icon), "{icon}");
        }
        let long = format!("👍{}", "\u{200D}👍".repeat(12));
        for icon in ["", "a", "1", "🎉🎉", "🎉 a", "\u{7}", "ä", &long] {
            assert!(!is_emoji(icon), "{icon}");
        }
        let list = |icon: &str| ListValues {
            name: " Party ".to_string(),
            shared: true,
            icon: Some(icon.to_string()),
        };
        let checked = list(" 🎉 ").check().unwrap();
        assert_eq!((&*checked.name, checked.shared), ("Party", true));
        assert_eq!(checked.icon.as_deref(), Some("🎉"));
        assert_eq!(list(" ").check().unwrap().icon, None);
        assert_eq!(errors(list("ab").check()), [&texts::INVALID_ICON]);
    }

    #[test]
    fn checks_the_names_of_lists_and_categories() {
        let list = |name: String| ListValues {
            name,
            ..ListValues::default()
        };
        let category = |name: String| CategoryValues {
            name,
            icon: Some("ab".to_string()),
        };
        assert!(list("x".repeat(64)).check().is_ok());
        for name in [String::new(), "x".repeat(65), "a\u{85}b".to_string()] {
            assert_eq!(errors(list(name).check()), [&texts::INVALID_LIST_NAME]);
        }
        // The emoji counts twice.
        assert_eq!(
            errors(category(format!("{}🎉", "x".repeat(31))).check()),
            [&texts::INVALID_CATEGORY_NAME, &texts::INVALID_ICON]
        );
        assert_eq!(
            errors(category("x".repeat(32)).check()),
            [&texts::INVALID_ICON]
        );
    }

    #[test]
    fn grocery_3_finds_the_same_names() {
        let key = name_key("Äpfel");
        for name in ["äpfel", "ÄPFEL", " A\u{308}pfel ", "a\u{308}pfel"] {
            assert_eq!(name_key(name), key, "{name}");
        }
        assert_eq!(name_key("Milk  \t bread"), name_key("milk bread"));
        assert_ne!(name_key("Müsli"), name_key("Musli"));
    }
}
