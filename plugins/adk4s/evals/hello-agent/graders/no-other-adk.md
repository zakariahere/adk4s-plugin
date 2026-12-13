---
type: regex
target: { source: file, path: Main.scala }
pattern: 'com\.google\.adk|\.builder\(\)|model\s*=\s*"|google\.adk|Flowable|Single<'
match: not_contains
---
