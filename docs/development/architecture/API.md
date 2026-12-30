# API

What the endpoints of the HTTP API have in common. The rules of this document have the prefix `API`.

- `API-1` **One form for every error.** Each error of the API answers `{"errors": [...]}`, with one entry for each
  problem and at least one entry. This includes an error that occurs before the request gets to its endpoint, e.g. a
  missing token or an unknown path. The one exception is the health, which answers its usual content also when the
  node is `unavailable`.
- `API-2` **Each entry has the same parts.** An entry of `errors` is, e.g.,
  `{"code": "mail.invalid_port", "severity": "error", "message": "The port must be a number from 1 to 65535.", "field": "port"}`:
  - `API-2.1` `code` says which problem it is (`API-3`).
  - `API-2.2` `severity` is `error` or `warning` (`API-6`).
  - `API-2.3` `message` describes the problem to the user (`API-4`).
  - `API-2.4` `field` is the name of the value in the request that has the problem. In a nested value, it is the path
    with dots, e.g. `items.0.name`. The entry has no `field` if the problem belongs to no single value.
- `API-3` **An error code never changes.** The code is the same in all languages, e.g. `grocery.list_exists`. It
  starts with the type of its module, or with `api` if the error belongs to no module. A client uses the status, the
  code, the severity or the field to decide what to do, never the message. The code of a deleted error is never used
  again.
- `API-4` **An error message is for the user.** The message is one sentence that a user understands without the name
  of the field. It is in the language that the request prefers (`Accept-Language`), and in English if blcks does not
  have that language.
- `API-5` **A validation tells all problems.** The node checks all values of a request before it changes anything, and
  answers all problems together. It leaves out only a check that needs a different value to be valid first.
- `API-6` **Only an error rejects a request.** If one entry has the severity `error`, the node changes nothing. If all
  entries are warnings, the node does what the request says, and the usual content of the answer also has `errors`
  with the warnings. An answer without problems has no `errors`.
- `API-7` **An unexpected error shows no details.** The answer is a 500 with a general message. The node writes the
  cause to its log. No answer contains an internal error text or a secret, also not the secret value that is not valid.
- `API-8` **The status says the kind of error.** The kinds are:
  - `API-8.1` 400: the request is malformed, or a value in it is not valid.
  - `API-8.2` 401: the login is missing or not accepted. 403: the login does not have the right to do this.
  - `API-8.3` 409: the request is valid, but conflicts with the current state, e.g. the name exists or the module is off.
  - `API-8.4` 413: the content is too large. 415: the type of the content is not supported.
  - `API-8.5` 429: there were too many requests. 507: there is no room for more data.
  - `API-8.6` 502: an external service failed. 503: the node cannot do this now, and nothing was changed.
  - `API-8.7` 504: the change is not confirmed, and can still occur.
- `API-9` **A 404 is only for the path.** A 404 says that the thing in the path does not exist, or that the login
  cannot see it. If a different thing that the request names does not exist, e.g. the category of a new item, the
  answer is a 422 with the `field` that names it.
- `API-10` **The API has its own types.** Each content that the API receives or sends has a type that is only for the
  API. A type that a module uses internally, stores or sends to other nodes is never a part of a request or an answer.
  Thus a change of the stored data or of the messages between nodes never changes the API by accident.
- `API-11` **Each module defines its own endpoints.** A module has the API types of its endpoints, and converts them
  from and to its internal types. It never uses the API types of another module. The part of blcks that serves the API
  defines only the endpoints that belong to no module or that are the same for different modules, e.g. the settings.
  The details of the health of a module (`MODULE-4`) are not an API type.
- `API-12` **The name of an API type says its direction.** A type that the API receives is a `<name>Request`, and a type
  that it sends is a `<name>Response`, also when it is a part of another type. The one exception is an entry of
  `errors` (`API-2`), which is an `ApiErrorMessage`.
- `API-13` **Each API type is in a `model` module.** Each component of the API has its own module `model`, e.g.
  `grocery::api::model`. It has all API types of the component and their conversions, and nothing else. No API type is
  in a different place. (RULE-11[OK])
