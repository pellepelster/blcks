# ADR 0001: The console translates the service configuration texts

Status: accepted, 2026-09-13

## Context

The controller serves the create wizard and the editor of each service type as a
`ServiceFrontendConfiguration`. Its titles, descriptions and choice labels are English string
literals in the service managers. The console has one catalog for each locale. It resolves the
locale from the Keycloak token claim and from the choice of the reader, and it keeps that choice in
the browser. The controller has no locale handling, and no API client other than the console shows
these texts.

## Decision

The controller sends English defaults next to stable ids. The console translates the texts from its
catalog, keyed by service type, step id, container id, option attribute path and choice name. A
text the catalog does not have is shown as the controller sent it. English lives in the Kotlin code
only; the English catalog map is empty.

The console applies the translation once, where a configuration arrives, and computes it from the
catalog signal. A locale switch re-renders the configuration without a new request.

## Alternatives

Spring `MessageSource` with `messages_<locale>.properties` and an `Accept-Language` locale
resolver. Rejected for now: the locale lives in the console, each switch would need a new request,
and no other client shows the texts. This is the route to take when an API client, for example the
CLI, must show translated texts.

## Consequences

- The ids are part of the contract between the controller and the console. A renamed id drops
  its translations without an error.
- A new text needs a catalog entry for each locale other than English.
- Validation messages, link variable groups, connect ports and metric charts still arrive in
  English. Error messages carry a code and can follow the same route.
- See `localizeConfiguration` in the console and `services.configuration` in the catalogs.
