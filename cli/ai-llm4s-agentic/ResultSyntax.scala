package agents

import org.llm4s.types.Result

extension [A](result: Result[A])

  /** Direct-style (Ox): ein llm4s-`Left` wird zur Exception mit Kontext. */
  def orThrow(context: String): A = result.fold(error => throw RuntimeException(s"$context: ${error.formatted}"), identity)
