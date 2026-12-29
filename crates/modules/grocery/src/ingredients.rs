//! Asks an AI for the ingredients of a recipe, or for the items of a shopping list, in a photo.

use std::time::Duration;

use blcks_module_openrouter::{OpenRouterError, Question};
use serde_json::{Value, json};

/// Found with photos of real recipes.
const PROMPT: &str = include_str!("ingredients_prompt.txt");

const TIMEOUT: Duration = Duration::from_secs(90);

pub(crate) fn question<'a>(image: &'a [u8], content_type: &'a str) -> Question<'a> {
    Question {
        prompt: PROMPT,
        image,
        content_type,
        schema: Some(schema()),
        timeout: TIMEOUT,
    }
}

/// As the model read it. It is not checked, e.g. the name can have any length.
#[derive(Clone, Debug, PartialEq)]
pub(crate) struct Ingredient {
    pub(crate) name: String,
    /// `None` if the recipe has none, e.g. for salt.
    pub(crate) quantity: Option<f64>,
    /// `None` for a number of things, e.g. 2 onions.
    pub(crate) unit: Option<String>,
}

/// Providers that ignore it still get the form of the answer from the prompt.
fn schema() -> Value {
    json!({
        "name": "ingredients",
        "strict": true,
        "schema": {
            "type": "object",
            "properties": {
                "ingredients": {
                    "type": "array",
                    "items": {
                        "type": "object",
                        "properties": {
                            "name": { "type": "string" },
                            "quantity": { "type": ["number", "null"] },
                            "unit": { "type": ["string", "null"] },
                        },
                        "required": ["name", "quantity", "unit"],
                        "additionalProperties": false,
                    },
                },
            },
            "required": ["ingredients"],
            "additionalProperties": false,
        },
    })
}

pub(crate) fn parse(answer: &str) -> Result<Vec<Ingredient>, OpenRouterError> {
    // Some models put the JSON into a block of code.
    let answer = answer.trim();
    let answer = answer.strip_prefix("```").unwrap_or(answer);
    let answer = answer.strip_prefix("json").unwrap_or(answer);
    let answer = answer.strip_suffix("```").unwrap_or(answer);
    let answer: Value =
        serde_json::from_str(answer).map_err(|_| OpenRouterError::UnexpectedAnswer)?;
    let ingredients = answer["ingredients"].as_array();
    let ingredients = ingredients.ok_or(OpenRouterError::UnexpectedAnswer)?;
    let ingredients = ingredients.iter().filter_map(|ingredient| {
        Some(Ingredient {
            name: ingredient["name"].as_str()?.to_string(),
            quantity: ingredient["quantity"].as_f64(),
            unit: ingredient["unit"].as_str().map(str::to_string),
        })
    });
    Ok(ingredients.collect())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_the_answer_of_a_model() {
        let json = r#"{"ingredients": [
            {"name": "Mehl", "quantity": 250, "unit": "g"},
            {"name": "Salz", "quantity": null, "unit": null},
            {"quantity": 1},
            5
        ]}"#;
        let ingredient = |name: &str, quantity, unit: Option<&str>| Ingredient {
            name: name.to_string(),
            quantity,
            unit: unit.map(str::to_string),
        };
        let expected = [
            ingredient("Mehl", Some(250.0), Some("g")),
            ingredient("Salz", None, None),
        ];
        for answer in [
            json.to_string(),
            format!("```json\n{json}\n```"),
            format!(" ```\n{json}```\n"),
        ] {
            assert_eq!(parse(&answer).unwrap(), expected);
        }
        assert_eq!(parse(r#"{"ingredients": []}"#).unwrap(), []);
        for answer in ["", "no", "[]", "{}", r#"{"ingredients": 5}"#] {
            assert_eq!(parse(answer), Err(OpenRouterError::UnexpectedAnswer));
        }
    }
}
