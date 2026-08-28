# java-spring example

A self-contained Spring Boot application that counts how often it has been visited and answers in
the format the caller asked for. It is its own Gradle build - it is not part of the blcks build and
has its own wrapper, so it can be copied out of this repository and still work.

## Building

    ./gradlew dist

The archive lands at `build/distributions/dist.zip`, produced by Gradle's standard `application`
plugin. It unpacks to a single directory holding the start scripts and every runtime dependency:

    dist/
      bin/java-spring-example        # and .bat for windows
      lib/*.jar

## Running

    unzip dist.zip
    ./dist/bin/java-spring-example

The application listens on port 8080. `./gradlew bootRun` runs it without packaging.

## What it does

Every request to `/` records a visit and reports how many there have been.

Where the visits are kept depends on whether the service is linked to a database. Linked, they go
into a `visits` table in postgres - one row per visit - so the count survives a restart and is
shared by every instance connected to it. Unlinked, they stay in the process: restarting resets
the count, and two instances count separately.

## The database

The application reads the environment variables a blcks link hands over. It expects a link to a
`postgresql-standalone` service named `database1`, for the database `hello-world` it holds:

    BLCKS_DATABASE1_HOST                     the machine the instance runs on
    BLCKS_DATABASE1_PORT                     the port it listens on
    BLCKS_DATABASE1_HELLO_WORLD_DATABASE     the database
    BLCKS_DATABASE1_HELLO_WORLD_USER         its admin user, created with the database
    BLCKS_DATABASE1_HELLO_WORLD_PASSWORD     that user's password

`BLCKS_DATABASE1_HOST` is what the application looks at: set, it starts on the `database` profile
and connects; absent, it starts on the `memory` profile with no datasource at all.

The table is the application's own. Liquibase creates it on start-up from
`src/main/resources/db/changelog/db.changelog-master.yaml`, with the admin user the link named -
so the application owns its schema rather than expecting somebody to have prepared one.

The representation follows the request's `Accept` header:

    $ curl -H 'Accept: application/json' localhost:8080/
    {"visited":1}

    $ curl localhost:8080/
    <!doctype html>
    ...
    <p>This service has been visited <strong>2</strong> time(s).</p>

Only an explicit `application/json` returns json. A wildcard (`*/*`, what a plain `curl` sends) and
a browser's `text/html,...,*/*;q=0.8` both get the page, so html is the default rather than the
exception.
