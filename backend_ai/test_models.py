"""Make one synthetic live request to verify Gemini API availability."""

from main import API_KEY, MODEL, create_gemini_client, generate_content_with_retries

if not API_KEY:
    raise SystemExit("GEMINI_API_KEY is required for this smoke test.")

client = create_gemini_client()
print(f"Calling Gemini model {MODEL}...", flush=True)

try:
    response = generate_content_with_retries(client, "Say hello in one sentence.")
    if not response.text or not response.text.strip():
        raise RuntimeError("Gemini returned an empty answer.")
    print("SUCCESS:", response.text.strip())
except Exception as error:
    print(
        "Gemini call failed "
        f"(status={getattr(error, 'code', None)}, "
        f"type={getattr(error, 'error_type', type(error).__name__)})."
    )
    raise SystemExit(1) from None
finally:
    client.close()
