---
name: frontend-review
description: Review the blcks Angular console for button placement and color, missing error states on remote calls, and inconsistencies between entity lists and entity views. Use when asked to review the frontend, check UI consistency, or audit error handling in blcks-frontend.
---

# frontend-review

A read-only review of `blcks-frontend/src/app`. Report findings. Change code only when the user
asks for a fix.

## The rules are not in this file

[doc/architecture/FRONTEND.md](../../../doc/architecture/FRONTEND.md) holds them. Read it first -
all of it. Its **Reviewing the console** section is the checklist; the sections above that give the
reason behind each rule, which is what tells a finding from a preference.

This file holds the procedure alone: how to find each surface, and how to report. When the code and
the document disagree, the document wins - unless the code is right and the document is stale,
which is a finding against the document.

## 1. Set the scope

Take the scope from the user's request. Without one, review the changed files:

```bash
git diff --name-only main...HEAD -- blcks-frontend/src/app
```

Review the whole app only when the user asks for a full audit. Name the scope in the report.

## 2. Find the surfaces

Buttons:

```bash
grep -rn "btn-group-sm" blcks-frontend/src/app --include='*.html'
grep -rn "pageAction\|sectionAction" blcks-frontend/src/app --include='*.html'
grep -rhoE 'btn btn-[a-z-]+( btn-[a-z-]+)?' blcks-frontend/src/app | sort | uniq -c | sort -rn
```

Remote calls - sort every hit into a read or a mutation, because the rule differs:

```bash
grep -rn "subscribe({" blcks-frontend/src/app --include='*.ts' | grep -v spec
grep -rn "toErrorMessages" blcks-frontend/src/app --include='*.ts' | grep -v spec
```

Then open the template of every component those hits are in. A read that renders its answer with no
error branch is the defect this review exists to find, and no grep over the `.ts` file shows it.

Lists and views - read them together, not one at a time:

```bash
ls blcks-frontend/src/app/*/*-list/*.html
ls -d blcks-frontend/src/app/*/*-view*
```

## 3. Report

Group the findings by the four areas: buttons, remote calls, entity lists, entity views. Give the
file and line, the rule, and what the code does instead. Rank real defects first - a swallowed
error is worse than a button of the wrong colour.

A class list in a different order (`btn-sm btn-primary` against `btn-primary btn-sm`) changes
nothing on screen. Note it once at the end, never once per file.

Say plainly which parts of the app you read and which you did not.
