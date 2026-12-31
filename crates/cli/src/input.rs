//! Reads what is not a parameter, e.g. secrets, which other processes could see there.

use std::io::{self, IsTerminal, Read, Write};

use crate::error::Error;

/// Asks for a value, which is not shown if it is secret. Without a terminal it is the next line of the input.
pub(crate) fn ask(label: &str, secret: bool) -> Result<String, Error> {
    let input = io::stdin();
    if input.is_terminal() && secret {
        return Ok(rpassword::prompt_password(format!("{label}: "))?);
    }
    if input.is_terminal() {
        eprint!("{label}: ");
        io::stderr().flush()?;
    }
    let mut line = String::new();
    if input.read_line(&mut line)? == 0 {
        return Err(Error::input(format!("there is no value for {label}")));
    }
    Ok(line.trim_end_matches(['\n', '\r']).to_string())
}

pub(crate) fn read_all() -> Result<String, Error> {
    let mut text = String::new();
    io::stdin().read_to_string(&mut text)?;
    Ok(text)
}

/// Fails unless the user agrees.
pub(crate) fn confirm(question: &str, yes: bool) -> Result<(), Error> {
    if yes {
        return Ok(());
    }
    if !io::stdin().is_terminal() {
        return Err(Error::input("add --yes, because nobody can be asked"));
    }
    let answer = ask(&format!("{question} [y/N]"), false)?;
    if matches!(answer.trim().to_lowercase().as_str(), "y" | "yes") {
        Ok(())
    } else {
        Err(Error::input("nothing was changed"))
    }
}
