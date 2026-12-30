# Code

How the source code of blcks is organized. The rules of this document have the prefix `CODE`.

- `CODE-1` **All constants are in `constants.rs`.** Each crate has one file `constants.rs` with all its constants, also
  the ones that only one function uses. Thus a reader finds all fixed values of a crate in one place. A constant that
  belongs to a type is with its type, and a constant that only tests use is with the tests. (RULE-11[OK])
- `CODE-2` **All data transfer types are in a `model` module.** A data transfer type only carries data into a node or
  out of it, e.g. a request of the API, a message between nodes, the details of a health or a stored value. Each
  component has them in its own module `model`, with their conversions. (RULE-11[OK])
- `CODE-3` **All settings are defined in `settings.rs`.** Each module that has a configuration, user settings or an off
  switch describes them in its own file `settings.rs`, and nowhere else. A setting that only tests use is with the
  tests. (RULE-11[OK])
