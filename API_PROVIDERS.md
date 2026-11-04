# API_PROVIDERS
Формат | Путь запроса | Авторизация по умолчанию | Токены/усечение
openai_chat | {base}/chat/completions, модели {base}/models | Bearer | usage.prompt_tokens/completion_tokens, finish_reason=length
anthropic | {base}/messages, модели {base}/models | заголовок x-api-key + anthropic-version 2023-06-01 | usage.input_tokens/output_tokens, stop_reason=max_tokens
gemini | {base}/models/{model}:generateContent, модели {base}/models | заголовок x-goog-api-key (или ?key=) | usageMetadata, finishReason=MAX_TOKENS
Ошибки: 401 AUTH, 403/404 NO_ACCESS, 429 RATE_LIMIT (Retry-After), 408/504 TIMEOUT, 5xx SERVER, прочие 4xx FORMAT, не-JSON BAD_RESPONSE, сеть NO_NETWORK. Ключ в сообщениях заменяется на ***.
Повтор: один раз при RATE_LIMIT/SERVER/TIMEOUT. Только HTTPS (http — localhost/127.0.0.1).
