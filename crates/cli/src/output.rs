//! Writes results, as tables for people or as JSON for scripts.

use std::io::{self, ErrorKind, Write};

use serde_json::Value;

/// Written at once. It is no error if nobody reads all of it, e.g. `head`.
pub(crate) fn write(text: &str) -> io::Result<()> {
    let mut output = io::stdout().lock();
    match output
        .write_all(text.as_bytes())
        .and_then(|()| output.flush())
    {
        Err(error) if error.kind() == ErrorKind::BrokenPipe => Ok(()),
        result => result,
    }
}

pub(crate) fn write_json(value: &Value) -> io::Result<()> {
    if value.is_null() {
        return Ok(());
    }
    write(&format!("{value:#}\n"))
}

/// The columns are as wide as their longest value.
pub(crate) fn table<const N: usize>(head: [&str; N], rows: &[[String; N]]) -> String {
    let head = head.map(str::to_string);
    let rows: Vec<_> = std::iter::once(&head)
        .chain(rows)
        .map(|row| row.each_ref().map(|value| printable(value)))
        .collect();
    let mut widths = [0; N];
    for row in &rows {
        for (width, value) in widths.iter_mut().zip(row) {
            *width = value.chars().count().max(*width);
        }
    }
    let mut table = String::new();
    for row in &rows {
        let mut line = String::new();
        for (value, width) in row.iter().zip(widths) {
            line.push_str(&format!("{value:width$}  "));
        }
        table.push_str(line.trim_end());
        table.push('\n');
    }
    table
}

/// So that a stored value can not control the terminal.
pub(crate) fn printable(text: &str) -> String {
    text.replace(char::is_control, "\u{FFFD}")
}

/// A text without quotation marks, everything else as JSON.
pub(crate) fn plain(value: &Value) -> String {
    match value {
        Value::String(text) => text.clone(),
        other => other.to_string(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn aligns_the_columns() {
        let rows = [
            ["ä".to_string(), "long value".to_string()],
            ["\x1b[2J".to_string(), String::new()],
        ];
        assert_eq!(
            table(["NAME", "VALUE"], &rows),
            "NAME  VALUE\nä     long value\n\u{FFFD}[2J\n"
        );
    }
}
