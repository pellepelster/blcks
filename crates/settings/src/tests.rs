use std::collections::BTreeMap;

use blcks_problem::{Problem, in_english};
use serde_json::{Value, json};

use super::*;

const fn text(default: &'static str, secret: bool) -> SettingType {
    SettingType::Text {
        default,
        max_length: 5,
        secret,
    }
}

const fn choice(default: &'static str) -> SettingType {
    const CHOICES: &[Choice] = &[
        Choice {
            value: "a",
            label: "A",
        },
        Choice {
            value: "b",
            label: "B",
        },
    ];
    SettingType::Choice {
        default,
        choices: CHOICES,
    }
}

const fn setting(name: &'static str, setting_type: SettingType) -> Setting {
    Setting::new(name, "Label", "Description", setting_type)
}

static ON: Setting = setting("enabled", SettingType::Switch { default: false });
static NAME: Setting = setting("name", text("ab", false));
static KEY: Setting = setting("key", text("", true));
static CHOICE: Setting = setting("choice", choice("a"));

fn all() -> Vec<&'static Setting> {
    vec![&ON, &NAME, &KEY, &CHOICE]
}

fn stored(values: Value) -> BTreeMap<SettingName, Value> {
    let values = values.as_object().unwrap().clone().into_iter();
    values
        .map(|(name, value)| (SettingName::parse(&name).unwrap(), value))
        .collect()
}

fn values(values: Value) -> Settings {
    Settings::new(stored(values))
}

fn change(values: &Settings, changes: Value) -> Result<Settings, Vec<Problem>> {
    let (changes, problems) = accept(&all(), changes.as_object().unwrap());
    if problems.is_empty() {
        Ok(values.with(&changes))
    } else {
        Err(problems)
    }
}

#[test]
fn module_6_values_can_be_changed() {
    let values = values(json!({}));
    assert!(!values.switch(&ON));
    assert_eq!(values.text(&NAME), "ab");
    assert_eq!(values.text(&CHOICE), "a");
    let changes = json!({ "enabled": true, "name": " äöüßé ", "key": "k", "choice": "b" });
    let changed = change(&values, changes).unwrap();
    assert!(changed.switch(&ON));
    assert_eq!(changed.text(&NAME), "äöüßé");
    assert_eq!(changed.text(&KEY), "k");
    assert_eq!(changed.text(&CHOICE), "b");
    // Everything else stays the same.
    let changed = change(&changed, json!({ "enabled": false, "key": "" })).unwrap();
    assert!(!changed.switch(&ON) && changed.text(&KEY).is_empty());
    assert_eq!(changed.text(&NAME), "äöüßé");
    // The default is not stored, because another version can have a different one.
    let new = json!({ "enabled": false, "key": "", "name": "a" });
    let new = accept(&all(), new.as_object().unwrap()).0;
    let new: Vec<_> = (new
        .iter()
        .map(|(name, value)| (name.as_str(), value.clone())))
    .collect();
    let expected = [("enabled", None), ("key", None), ("name", Some(json!("a")))];
    assert_eq!(new, expected);
}

#[test]
fn api_5_api_7_tells_all_problems_without_the_values() {
    let values = values(json!({}));
    let changes = json!({
        "enabled": "secret",
        "name": 5,
        "key": "secret",
        "choice": "secret",
        "secret": "secret",
    });
    let problems = change(&values, changes).unwrap_err();
    assert_eq!(problems.len(), 5);
    assert!(!in_english(&problems).contains("secret"), "{problems:?}");
    let mut fields: Vec<_> = problems.iter().map(|problem| problem.field()).collect();
    fields.sort_unstable();
    let expected = ["choice", "enabled", "key", "name", "secret"];
    assert_eq!(fields, expected.map(Some));
    assert!(change(&values, json!({ "name": "a\nb" })).is_err());
    // Nothing is changed if only one is wrong.
    assert!(change(&values, json!({ "enabled": true, "name": "123456" })).is_err());
}

#[test]
fn module_6_secrets_are_not_shown() {
    let values = values(json!({ "key": "k123" }));
    assert_eq!(
        values.secrets(&all()),
        *json!({ "key": true }).as_object().unwrap()
    );
    let public = json!({ "enabled": false, "name": "ab", "choice": "a" });
    assert_eq!(values.public(&all()), *public.as_object().unwrap());
    assert!(!format!("{values:?}").contains("k123"));
    let empty = change(&values, json!({ "key": "" })).unwrap();
    assert_eq!(empty.secrets(&all())["key"], false);
}

#[test]
fn values_of_other_versions_are_not_used() {
    let values = values(json!({ "new": 1, "name": "too long", "choice": "c", "enabled": 1 }));
    assert_eq!(values.text(&NAME), "ab");
    assert_eq!(values.text(&CHOICE), "a");
    assert!(!values.switch(&ON));
    assert!(!values.public(&all()).contains_key("new"));
}

#[test]
fn naming_1_setting_names_are_valid() {
    let long = "a".repeat(63);
    for name in ["a", "api-key", "s3", &long] {
        assert_eq!(SettingName::parse(name).unwrap().to_string(), name);
    }
    for name in [
        "",
        "3s",
        "-a",
        "a-",
        "Key",
        "a_b",
        "a/b",
        "a.b",
        "ä",
        &(long + "a"),
    ] {
        assert_eq!(SettingName::parse(name), None, "{name}");
        let name: &'static str = name.to_string().leak();
        assert!(std::panic::catch_unwind(|| SettingName::new(name)).is_err());
    }
}

#[test]
fn module_6_rejects_wrong_descriptions() {
    for setting in all() {
        setting.check().unwrap();
    }
    for (message, setting_type) in [
        (
            "default of the setting a is not valid",
            text("123456", false),
        ),
        ("default of the setting a is not valid", choice("c")),
        ("secret", text("a", true)),
    ] {
        let error = setting("a", setting_type).check().unwrap_err();
        assert!(error.contains(message), "{error}");
    }
    let name = |name| std::panic::catch_unwind(|| setting(name, choice("a"))).is_err();
    assert!(name("api_key") && name("") && !name("api-key"));
}
