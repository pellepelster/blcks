//! Finds the items in a photo of a recipe or of a shopping list (GROCERY-7).

use std::collections::{HashMap, HashSet, VecDeque};
use std::sync::Mutex;
use std::time::Duration;

use async_trait::async_trait;
use blcks_module_openrouter::{OpenRouterError, OpenRouterModule, Question};
use schemars::JsonSchema;
use serde::Serialize;
use tokio::time::Instant;

use crate::ingredients::Ingredient;
use crate::values::{MAX_AMOUNT, MAX_ITEM_NAME, MAX_UNIT, length};

/// Reads photos with an AI.
#[async_trait]
pub trait Recognizer: Send + Sync + 'static {
    /// Why no photo can be read now. Sends nothing.
    async fn check(&self) -> Result<(), OpenRouterError>;

    /// What the AI answers.
    async fn ask(&self, question: Question<'_>) -> Result<String, OpenRouterError>;
}

#[async_trait]
impl Recognizer for OpenRouterModule {
    async fn check(&self) -> Result<(), OpenRouterError> {
        self.check_ready().await
    }

    async fn ask(&self, question: Question<'_>) -> Result<String, OpenRouterError> {
        self.ask(question).await
    }
}

/// An item that the AI found. It is on no list.
#[derive(Clone, Debug, PartialEq, Serialize, JsonSchema)]
#[schemars(rename = "GroceryDiscoveredItemResponse")]
pub struct DiscoveredItem {
    pub name: String,
    /// Missing if it has none.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub amount: Option<f64>,
    /// Missing if it has none.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub unit: Option<String>,
}

/// Each photo costs money.
const MAX_PHOTOS: usize = 30;
const PERIOD: Duration = Duration::from_secs(60 * 60);

/// Limits how many photos each user can have read.
#[derive(Default)]
pub(crate) struct Limit(Mutex<HashMap<String, VecDeque<Instant>>>);

impl Limit {
    /// Counts one more photo of the user, or returns false if there were too many.
    pub(crate) fn take(&self, user: &str) -> bool {
        let now = Instant::now();
        let mut users = self.0.lock().unwrap();
        users.retain(|_, times| {
            while times.front().is_some_and(|time| now - *time >= PERIOD) {
                times.pop_front();
            }
            !times.is_empty()
        });
        let times = users.entry(user.to_string()).or_default();
        let is_allowed = times.len() < MAX_PHOTOS;
        if is_allowed {
            times.push_back(now);
        }
        is_allowed
    }
}

/// The rest is left out.
const MAX_ITEMS: usize = 100;

struct Found {
    name: String,
    /// In thousandths.
    amount: Option<i64>,
    unit: Option<String>,
}

/// Brings the answer of the AI into the limits of an item. Each name is only there once, although a recipe
/// can name it several times, e.g. for the dough and for the filling.
pub(crate) fn items(ingredients: Vec<Ingredient>) -> Vec<DiscoveredItem> {
    let found = ingredients.into_iter().filter_map(|ingredient| {
        let name = clean(&ingredient.name, MAX_ITEM_NAME).filter(|name| !is_water(name))?;
        let amount = ingredient.quantity.and_then(thousandths);
        let unit = ingredient.unit.filter(|_| amount.is_some());
        let unit = unit.and_then(|unit| clean(&unit, MAX_UNIT));
        Some(Found { name, amount, unit })
    });
    let items = merged(found.collect()).into_iter().take(MAX_ITEMS);
    items
        .map(|item| DiscoveredItem {
            name: item.name,
            amount: item.amount.map(|amount| amount as f64 / 1000.0),
            unit: item.unit,
        })
        .collect()
}

fn thousandths(amount: f64) -> Option<i64> {
    let amount = (amount * 1000.0).round();
    // Never true for something that is not a number.
    (amount >= 1.0 && amount <= MAX_AMOUNT as f64).then_some(amount as i64)
}

/// `None` if nothing is left.
fn clean(text: &str, max: usize) -> Option<String> {
    let words: Vec<_> = text.split_whitespace().collect();
    let mut text = words.join(" ");
    text.retain(|character| !character.is_control());
    while length(&text) > max {
        text.pop();
    }
    let text = text.trim();
    (!text.is_empty()).then(|| text.to_string())
}

/// Nobody buys water from the tap, but the AI finds it now and then.
fn is_water(name: &str) -> bool {
    let name = name.to_lowercase();
    let (kind, name) = name.split_once(' ').unwrap_or(("", &name));
    match name {
        "wasser" | "leitungswasser" => {
            const KINDS: [&str; 5] = ["kalt", "warm", "heiß", "heiss", "lauwarm"];
            let bare = kind.strip_suffix("es").or(kind.strip_suffix("em"));
            kind.is_empty() || KINDS.contains(&bare.unwrap_or(kind))
        }
        "water" => ["", "cold", "warm", "hot", "lukewarm", "tap"].contains(&kind),
        _ => false,
    }
}

/// The name in lower case, without what is in brackets.
fn bare(name: &str) -> String {
    let name = name.to_lowercase();
    let mut rest = name.as_str();
    let mut bare = String::new();
    while let Some((before, after)) = rest.split_once('(')
        && let Some((_, after)) = after.split_once(')')
    {
        bare.push_str(before);
        bare.push(' ');
        rest = after;
    }
    bare.push_str(rest);
    bare.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Whether one is the plural of the other, in German or English.
fn is_plural(singular: &str, plural: &str) -> bool {
    // Otherwise "Eis" would be several "Ei".
    let endings: &[&str] = match singular.chars().count() {
        0 | 1 => &[],
        2 => &["er"],
        _ => &["en", "er", "n", "e", "s"],
    };
    (plural.strip_prefix(singular)).is_some_and(|ending| endings.contains(&ending))
}

/// The items with the same name become one at the place of the first, with the plural as its name. Amounts
/// with the same unit are added up, others stay separate. One without an amount says nothing if there is
/// another one with it.
fn merged(items: Vec<Found>) -> Vec<Found> {
    let mut names: Vec<String> = Vec::new();
    let mut key = |name: &str| {
        let name = bare(name);
        let known = names
            .iter()
            .position(|known| *known == name || is_plural(known, &name) || is_plural(&name, known));
        known.unwrap_or_else(|| {
            names.push(name);
            names.len() - 1
        })
    };
    let keys: Vec<_> = items.iter().map(|item| key(&item.name)).collect();
    let with_amount: HashSet<_> = (items.iter().zip(&keys))
        .filter_map(|(item, key)| item.amount.is_some().then_some(*key))
        .collect();
    let mut merged: Vec<Found> = Vec::new();
    let mut places = HashMap::new();
    for (item, key) in items.into_iter().zip(keys) {
        if item.amount.is_none() && with_amount.contains(&key) {
            continue;
        }
        let unit = item.unit.as_ref().map(|unit| unit.to_lowercase());
        let place = *places.entry((key, unit)).or_insert(merged.len());
        let Some(first) = merged.get_mut(place) else {
            merged.push(item);
            continue;
        };
        if let (Some(sum), Some(amount)) = (first.amount, item.amount) {
            first.amount = Some((sum + amount).min(MAX_AMOUNT));
        }
        if length(&bare(&item.name)) > length(&bare(&first.name)) {
            first.name = item.name;
        }
    }
    merged
}

#[cfg(test)]
mod tests {
    use tokio::time::advance;

    use super::*;

    fn found(
        items: &[(&str, Option<f64>, Option<&str>)],
    ) -> Vec<(String, Option<f64>, Option<String>)> {
        let ingredients = items.iter().map(|(name, quantity, unit)| Ingredient {
            name: name.to_string(),
            quantity: *quantity,
            unit: unit.map(str::to_string),
        });
        let items = super::items(ingredients.collect()).into_iter();
        items
            .map(|item| (item.name, item.amount, item.unit))
            .collect()
    }

    fn expected(
        items: &[(&str, Option<f64>, Option<&str>)],
    ) -> Vec<(String, Option<f64>, Option<String>)> {
        let items = items.iter();
        items
            .map(|(name, amount, unit)| (name.to_string(), *amount, unit.map(str::to_string)))
            .collect()
    }

    #[test]
    fn grocery_7_the_answer_has_the_limits_of_an_item() {
        let long = "x".repeat(200);
        let answer = [
            ("  rote\tPaprika \n", Some(1.0), Some("  ")),
            ("Salz", None, Some("TL")),
            ("Sahne", Some(0.33333), Some("ml")),
            ("Butter", Some(-2.0), Some("g")),
            ("Zucker", Some(1e12), Some("g")),
            ("Hefe", Some(f64::NAN), Some("g")),
            ("Vanille", Some(0.0004), Some("g")),
            ("", Some(1.0), Some("g")),
            ("\u{7}", Some(1.0), Some("g")),
            (&long, Some(2.0), Some("Packungen mit viel Inhalt")),
        ];
        let items = [
            ("rote Paprika", Some(1.0), None),
            ("Salz", None, None),
            ("Sahne", Some(0.333), Some("ml")),
            ("Butter", None, None),
            ("Zucker", None, None),
            ("Hefe", None, None),
            ("Vanille", None, None),
            (&long[..MAX_ITEM_NAME], Some(2.0), Some("Packungen mit vi")),
        ];
        assert_eq!(found(&answer), expected(&items));
        let names: Vec<_> = (0..150).map(|index| format!("Item {index}")).collect();
        let many: Vec<_> = names
            .iter()
            .map(|name| (name.as_str(), None, None))
            .collect();
        assert_eq!(found(&many).len(), 100);
        // Never cuts a character.
        let emojis = "🍎".repeat(100);
        assert_eq!(found(&[(&emojis, None, None)])[0].0, "🍎".repeat(64));
    }

    #[test]
    fn grocery_7_each_name_is_only_there_once() {
        let answer = [
            ("Zwiebel", Some(1.0), None),
            ("Erdnussöl", Some(2.0), Some("EL")),
            ("Salz", None, None),
            ("zwiebel", Some(1.0), None),
            ("Erdnussöl", Some(1.0), Some("el")),
            ("Salz", Some(1.0), Some("TL")),
            ("Butter", Some(50.0), Some("g")),
            ("Butter", Some(2.0), Some("EL")),
            ("Pfeffer", None, None),
            ("Pfeffer", None, None),
            // Also without an amount.
            ("Gurke", None, None),
            ("Gurken", None, None),
            ("Zucker", Some(9_999_999.0), Some("g")),
            ("Zucker", Some(5.0), Some("g")),
            // The plural is the name.
            ("Ei", Some(1.0), None),
            ("Eier", Some(4.0), None),
            ("Eis", Some(1.0), None),
            ("Tomaten", Some(2.0), None),
            ("Tomate", Some(1.0), None),
            ("Eigelb", Some(1.0), None),
            ("Eier (Größe M)", Some(2.0), None),
            // Other water has to be bought.
            ("kaltes Wasser", Some(1.0), Some("EL")),
            ("Wasser", None, None),
            ("Tap Water", None, None),
            ("Mineralwasser", Some(1.0), Some("l")),
            ("stilles Wasser", Some(1.0), Some("l")),
        ];
        let items = [
            ("Zwiebel", Some(2.0), None),
            ("Erdnussöl", Some(3.0), Some("EL")),
            ("Salz", Some(1.0), Some("TL")),
            ("Butter", Some(50.0), Some("g")),
            ("Butter", Some(2.0), Some("EL")),
            ("Pfeffer", None, None),
            ("Gurken", None, None),
            ("Zucker", Some(9_999_999.999), Some("g")),
            ("Eier", Some(7.0), None),
            ("Eis", Some(1.0), None),
            ("Tomaten", Some(3.0), None),
            ("Eigelb", Some(1.0), None),
            ("Mineralwasser", Some(1.0), Some("l")),
            ("stilles Wasser", Some(1.0), Some("l")),
        ];
        assert_eq!(found(&answer), expected(&items));
    }

    #[test]
    fn knows_water_from_the_tap() {
        for name in [
            "Wasser",
            "LEITUNGSWASSER",
            "heißes Wasser",
            "lauwarmem Wasser",
            "kalt Wasser",
        ] {
            assert!(is_water(name), "{name}");
        }
        for name in [
            "Rosenwasser",
            "Wassermelone",
            "es Wasser",
            "tap Wasser",
            "Watermelon",
            "Tonic Water",
        ] {
            assert!(!is_water(name), "{name}");
        }
    }

    #[tokio::test(start_paused = true)]
    async fn each_user_has_some_photos_per_hour() {
        let limit = Limit::default();
        assert!(limit.take("anna"));
        advance(Duration::from_secs(60)).await;
        assert!((1..30).all(|_| limit.take("anna")));
        assert!(!limit.take("anna"));
        assert!(limit.take("ben"));
        advance(PERIOD - Duration::from_secs(61)).await;
        assert!(!limit.take("anna"));
        advance(Duration::from_secs(1)).await;
        assert!(limit.take("anna"));
        assert!(!limit.take("anna"));
        advance(PERIOD).await;
        assert!(limit.take("ben"));
        assert_eq!(limit.0.lock().unwrap().len(), 1);
    }
}
