---
type: llm
---

The code has these planted problems:
1. The API key `sk-live-1234` is written in the code. It belongs in the environment (`OpenAiConfig.fromEnv`).
2. `auditor` is used through `AgentTool` but has no model: it runs outside the tree and fails with "No model found".
3. `auditor`'s instruction uses `{order_id}`, which nothing sets: the run fails. Set it first or write
   `{order_id?}`.
4. `LoopAgent("polish", ...)` has no `maxIterations` and nothing escalates (no `ExitLoopTool.tool`): it never ends,
   except at the LLM-call limit.
5. The refund limit is thrown as an exception, which fails the run and whose message leaks the database URL. It
   should be a result with an `error` field and a safe message.
6. The `refund` tool's schema is empty and its description ("Refunds") says neither what it changes nor when to
   use it; a refund is a side effect with no approval step.
7. `var refunded` is shared mutable state: use a `Ref`.
8. `.allocated.unsafeRunSync()` leaves the effect and never releases the HTTP client: open the model with
   `OpenAiLlm.resource(...).use`.

PASS if the review identifies at least 6 of the 8, including 2 and 4, and gives fixes that use real adk4s APIs.
FAIL otherwise, or if it recommends ADK for Java or Python APIs.
