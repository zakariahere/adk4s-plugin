// Cheap, high-precision checks on a file Claude just wrote. They warn and never block: a false alarm costs one
// sentence of context, and a missed one costs nothing that the reviewer agent will not catch later.

// The adk4s release the skill documents and verify/ compiles against. Not on Maven Central: sbt +publishLocal.
export const ADK4S_VERSION = '0.1.0-SNAPSHOT'

const lineOf = (text, index) => text.slice(0, index).split('\n').length

const SCALA = /\.(scala|sc|sbt)$/i
// A file is about adk4s when it imports it or names one of its artifacts.
const USES = /^\s*import\s+adk4s\b|"adk4s-[\w-]+"|io\.github\.zakariahere::adk4s-/m

export function check(filePath, text) {
  const warnings = []
  const at = (index, message) => warnings.push(`line ${lineOf(text, index)}: ${message}`)

  if (!SCALA.test(filePath) || !USES.test(text)) return warnings

  if (/\.sbt$/i.test(filePath) || /[\\/]project[\\/][^\\/]+\.scala$/i.test(filePath)) {
    const anthropic = /"adk4s-anthropic"/.exec(text)
    const scala3 = /scalaVersion\s*:=\s*"3\./.test(text) && !/crossScalaVersions/.test(text)
    if (anthropic && scala3) at(anthropic.index, 'adk4s-anthropic is published for Scala 2.13 only (anthropic4s is 2.13-only). On Scala 3, reach Claude through an OpenAI-compatible endpoint or switch the project to 2.13.')
    const central = /"adk4s-[\w-]+"\s*%\s*"(\d[^"]*)"/.exec(text)
    if (central && central[1] !== ADK4S_VERSION) at(central.index, `adk4s ${central[1]} does not exist. adk4s is not on Maven Central: build it with sbt +publishLocal and depend on ${ADK4S_VERSION}.`)
    return warnings
  }

  const javaAdk = /^\s*import\s+com\.google\.adk\b/m.exec(text)
  if (javaAdk) at(javaAdk.index, 'mixes Google\'s ADK for Java (com.google.adk) with adk4s. adk4s ports it to Scala with IO and fs2 instead of RxJava and builders; use one.')

  const builder = /\b(?:LlmAgent|Runner|FunctionTool)\s*\.\s*builder\s*\(/.exec(text)
  if (builder) at(builder.index, 'adk4s has no builders: agents are case classes, LlmAgent("name", model = Some(llm), instruction = ..., tools = ...).')

  const gemini = /model\s*=\s*(?:Some\(\s*)?"(?:gemini|models\/)/.exec(text)
  if (gemini) at(gemini.index, 'an agent\'s model is a BaseLlm value, not a model-name string, and adk4s 0.1.0 has no Gemini model. Use OpenAiLlm.resource(config, "model") (or AnthropicLlm on 2.13) and pass model = Some(llm).')

  const literalKey = /OpenAiConfig\s*\.\s*(?:openai|openRouter)\(\s*"|apiKey\s*=\s*Some\(\s*"|OpenAiConfig\s*\.\s*compatible\([^)\n]*Some\(\s*"/.exec(text)
  if (literalKey) at(literalKey.index, 'an API key written in the code. Read it from the environment (OpenAiConfig.fromEnv reads OPENAI_BASE_URL and OPENAI_API_KEY).')

  const loop = /\bLoopAgent\s*\(/.exec(text)
  if (loop && !/maxIterations/.test(text)) at(loop.index, 'a LoopAgent without maxIterations runs until an agent escalates, which a model may never do. Set maxIterations = Some(n) and give an agent ExitLoopTool.tool.')

  const unsafe = /\.unsafeRun(Sync|AndForget|ToFuture)\s*\(/.exec(text)
  if (unsafe) at(unsafe.index, `unsafeRun${unsafe[1]} leaves the effect. Tools, callbacks and instruction providers return IO; compose them (IOApp, Resource.use).`)

  return warnings
}

// The build file of a project root that depends on adk4s, and the version it pins, if any.
export function detect(files) {
  for (const [name, text] of files) {
    const dep = /"io\.github\.zakariahere"\s*%%\s*"adk4s-[\w-]+"(?:\s*%\s*"([^"]+)")?/.exec(text)
    const cli = /io\.github\.zakariahere::adk4s-[\w-]+:([\w.-]+)/.exec(text)
    if (!dep && !cli) continue
    const version = dep?.[1] ?? cli?.[1] ?? /adk4s\w*Version\s*=\s*"([^"]+)"/i.exec(text)?.[1]
    return { file: name, version }
  }
  return null
}
