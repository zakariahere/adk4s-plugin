// node --test test/
import test from 'node:test'
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { check, detect, ADK4S_VERSION } from '../plugins/adk4s/hooks/rules.mjs'

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..')
const hooks = path.join(root, 'plugins', 'adk4s', 'hooks')
const uses = 'import adk4s.agents.LlmAgent\nimport adk4s.runner.InMemoryRunner\n'

test('clean adk4s code passes', () => {
  const code = uses + 'val agent = LlmAgent("a", model = Some(llm), instruction = "Be brief.")\nInMemoryRunner(agent)\n'
  assert.deepEqual(check('A.scala', code), [])
})

test('every verify snippet is clean', () => {
  const dir = path.join(root, 'verify', 'src')
  const files = fs.readdirSync(dir, { recursive: true }).filter((f) => f.endsWith('.scala'))
  assert.ok(files.length > 5)
  for (const f of files) assert.deepEqual(check(f, fs.readFileSync(path.join(dir, f), 'utf8')), [], f)
  assert.deepEqual(check('build.sbt', fs.readFileSync(path.join(root, 'verify', 'build.sbt'), 'utf8')), [])
})

test('the scaffold template is clean', () => {
  const dir = path.join(root, 'plugins', 'adk4s', 'skills', 'new-agent', 'template')
  const files = fs.readdirSync(dir, { recursive: true }).filter((f) => /\.(scala|sbt)$/.test(f) && !/target/.test(f))
  assert.ok(files.length >= 4)
  for (const f of files) assert.deepEqual(check(f, fs.readFileSync(path.join(dir, f), 'utf8')), [], f)
})

test('ADK for Java, builders and Gemini model strings', () => {
  assert.match(check('A.scala', 'import com.google.adk.agents.LlmAgent\n' + uses).join(), /ADK for Java/)
  assert.match(check('A.scala', uses + 'LlmAgent.builder().name("a").build()').join(), /no builders/)
  assert.match(check('A.scala', uses + 'LlmAgent("a", model = "gemini-2.5-flash")').join(), /BaseLlm value/)
  assert.match(check('A.scala', uses + 'LlmAgent("a", model = Some("gemini-2.5-flash"))').join(), /BaseLlm value/)
  assert.deepEqual(check('A.scala', uses + 'LlmAgent("a", model = Some(llm))'), [])
})

test('API keys in code', () => {
  assert.match(check('A.scala', uses + 'OpenAiConfig.openai("sk-123")').join(), /API key/)
  assert.match(check('A.scala', uses + 'OpenAiConfig.compatible("http://x/v1", Some("sk-123"))').join(), /API key/)
  assert.match(check('A.scala', uses + 'OpenAiConfig.llamaServer.copy(apiKey = Some("sk-1"))').join(), /API key/)
  assert.deepEqual(check('A.scala', uses + 'OpenAiConfig.openai(sys.env("OPENAI_API_KEY"))\nOpenAiConfig.compatible(url, Some(key))'), [])
})

test('loops without a bound, and unsafeRunSync', () => {
  assert.match(check('A.scala', uses + 'LoopAgent("refine", List(editor))').join(), /maxIterations/)
  assert.deepEqual(check('A.scala', uses + 'LoopAgent("refine", List(editor), maxIterations = Some(3))'), [])
  assert.match(check('A.scala', uses + 'runner.run(u, s, m).unsafeRunSync()').join(), /leaves the effect/)
})

test('files that do not use adk4s are left alone', () => {
  assert.deepEqual(check('A.scala', 'val adk4s = 3\nLoopAgent("x", Nil)\nio.unsafeRunSync()'), [])
  assert.deepEqual(check('A.ts', 'import adk4s.agents.LlmAgent\nLoopAgent(x)'), [])
})

test('build files: versions that do not exist, and Claude on Scala 3', () => {
  const dep = (v) => `"io.github.zakariahere" %% "adk4s-core" % "${v}"`
  assert.match(check('build.sbt', dep('0.1.0')).join(), /not on Maven Central/)
  assert.deepEqual(check('build.sbt', dep(ADK4S_VERSION)), [])
  const claude3 = 'scalaVersion := "3.3.8"\n"io.github.zakariahere" %% "adk4s-anthropic" % "0.1.0-SNAPSHOT"'
  assert.match(check('build.sbt', claude3).join(), /Scala 2\.13 only/)
  assert.deepEqual(check('build.sbt', claude3.replace('3.3.8', '2.13.18')), [])
})

test('detect finds the dependency and its version', () => {
  assert.deepEqual(detect([['build.sbt', '"io.github.zakariahere" %% "adk4s-openai" % "0.1.0-SNAPSHOT"']]), { file: 'build.sbt', version: '0.1.0-SNAPSHOT' })
  assert.deepEqual(detect([['build.sbt', 'val adk4sVersion = "0.1.0-SNAPSHOT"\n"io.github.zakariahere" %% "adk4s-core" % adk4sVersion']]), { file: 'build.sbt', version: '0.1.0-SNAPSHOT' })
  assert.deepEqual(detect([['project.scala', '//> using dep io.github.zakariahere::adk4s-core:0.1.0-SNAPSHOT']]), { file: 'project.scala', version: '0.1.0-SNAPSHOT' })
  assert.equal(detect([['build.sbt', 'libraryDependencies += "org.typelevel" %% "cats-core" % "2.13.0"']]), null)
})

const run = (script, input) =>
  spawnSync(process.execPath, [path.join(hooks, script)], { input: JSON.stringify(input), encoding: 'utf8' })

test('check-scala.mjs emits additionalContext for a bad file and nothing for a clean one', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'adk-'))
  const bad = path.join(dir, 'Bad.scala')
  fs.writeFileSync(bad, uses + 'LoopAgent("x", List(a))')
  const out = run('check-scala.mjs', { hook_event_name: 'PostToolUse', tool_name: 'Write', tool_input: { file_path: bad } })
  assert.equal(out.status, 0)
  const json = JSON.parse(out.stdout)
  assert.equal(json.hookSpecificOutput.hookEventName, 'PostToolUse')
  assert.match(json.hookSpecificOutput.additionalContext, /maxIterations/)

  const good = path.join(dir, 'Good.scala')
  fs.writeFileSync(good, uses + 'LlmAgent("a", model = Some(llm))')
  const quiet = run('check-scala.mjs', { tool_input: { file_path: good } })
  assert.equal(quiet.status, 0)
  assert.equal(quiet.stdout, '')
})

test('check-scala.mjs survives garbage input and missing files', () => {
  const garbage = spawnSync(process.execPath, [path.join(hooks, 'check-scala.mjs')], { input: 'not json', encoding: 'utf8' })
  assert.equal(garbage.status, 0)
  assert.equal(run('check-scala.mjs', { tool_input: { file_path: '/no/such/file.scala' } }).status, 0)
})

test('session-start.mjs speaks up only in adk4s projects', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'adk-'))
  assert.equal(run('session-start.mjs', { cwd: dir, source: 'startup' }).stdout, '')
  fs.writeFileSync(path.join(dir, 'build.sbt'), '"io.github.zakariahere" %% "adk4s-core" % "0.1.0-SNAPSHOT"')
  const out = run('session-start.mjs', { cwd: dir, source: 'startup' })
  assert.equal(out.status, 0)
  assert.match(JSON.parse(out.stdout).hookSpecificOutput.additionalContext, /adk4s 0\.1\.0-SNAPSHOT \(build\.sbt\)/)
})
