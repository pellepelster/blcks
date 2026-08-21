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

Every request to `/` increments an in-memory counter and reports it. The count lives in the
process: restarting resets it, and two instances count separately.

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
