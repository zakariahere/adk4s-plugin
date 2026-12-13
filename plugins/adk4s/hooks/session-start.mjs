// SessionStart: when the project's build depends on adk4s, says so up front, so that Claude reaches for the adk4s
// skill instead of recalling ADK for Java or Python. Silent elsewhere.
import fs from 'node:fs'
import path from 'node:path'
import { detect } from './rules.mjs'

try {
  const input = JSON.parse(fs.readFileSync(0, 'utf8') || '{}')
  const root = typeof input.cwd === 'string' ? input.cwd : process.cwd()
  const read = (p) => {
    try {
      return fs.statSync(p).size < 256 * 1024 ? fs.readFileSync(p, 'utf8') : ''
    } catch {
      return ''
    }
  }
  const names = [
    ...safeList(root).filter((n) => n.endsWith('.sbt') || n === 'project.scala'),
    ...safeList(path.join(root, 'project')).filter((n) => n.endsWith('.scala') || n.endsWith('.sbt')).map((n) => path.join('project', n)),
  ]
  const found = detect(names.map((n) => [n, read(path.join(root, n))]))
  if (found) {
    const version = found.version ? ` ${found.version}` : ''
    const additionalContext =
      `This project depends on adk4s${version} (${found.file}), a Scala port of Google's Agent Development Kit ` +
      'on Cats Effect and fs2 (agents as case classes, IO and fs2.Stream, circe JSON, OpenAI-compatible and ' +
      'Claude models, MCP toolsets, otel4s tracing). Its API differs from ADK for Java and Python; the adk4s ' +
      'skill documents it with compiled examples, and the adk4s-reviewer agent checks code that uses it.'
    process.stdout.write(JSON.stringify({ hookSpecificOutput: { hookEventName: 'SessionStart', additionalContext } }))
  }
} catch {
  // Never get in the way of a session starting.
}
process.exit(0)

function safeList(dir) {
  try {
    return fs.readdirSync(dir)
  } catch {
    return []
  }
}
