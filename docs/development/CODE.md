# Code

How the source code of blcks is organized. The rules of this document have the prefix `CODE`.

- `CODE-1` **All constants are in `constants.rs`.** Each crate has one file `constants.rs` with all its constants, also
  the ones that only one function uses. Thus a reader finds all fixed values of a crate in one place. A constant that
  belongs to a type is with its type, and a constant that only tests use is with the tests. (RULE-11[OK])
