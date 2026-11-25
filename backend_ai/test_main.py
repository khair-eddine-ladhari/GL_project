import asyncio
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, call, patch

from fastapi import HTTPException

import main


class UpstreamError(Exception):
    def __init__(self, status):
        super().__init__("synthetic upstream failure")
        self.code = status


class GeminiRetryTests(unittest.TestCase):
    def test_retries_transient_statuses_with_bounded_exponential_backoff(self):
        response = SimpleNamespace(text="synthetic answer")
        generate_content = Mock(
            side_effect=[UpstreamError(503), UpstreamError(502), response]
        )
        client = SimpleNamespace(
            models=SimpleNamespace(generate_content=generate_content)
        )

        with patch("main.time.sleep") as sleep, patch(
            "main.random.uniform", return_value=0
        ):
            result = main.generate_content_with_retries(client, "synthetic prompt")

        self.assertIs(result, response)
        self.assertEqual(generate_content.call_count, 3)
        self.assertEqual(sleep.call_args_list, [call(1.0), call(2.0)])

    def test_retries_each_supported_transient_status(self):
        for status in sorted(main.RETRYABLE_STATUS_CODES):
            with self.subTest(status=status):
                response = SimpleNamespace(text="synthetic answer")
                generate_content = Mock(
                    side_effect=[UpstreamError(status), response]
                )
                client = SimpleNamespace(
                    models=SimpleNamespace(generate_content=generate_content)
                )

                with patch("main.time.sleep"), patch(
                    "main.random.uniform", return_value=0
                ):
                    result = main.generate_content_with_retries(
                        client, "synthetic prompt"
                    )

                self.assertIs(result, response)
                self.assertEqual(generate_content.call_count, 2)

    def test_does_not_retry_non_transient_status(self):
        generate_content = Mock(side_effect=UpstreamError(400))
        client = SimpleNamespace(
            models=SimpleNamespace(generate_content=generate_content)
        )

        with patch("main.time.sleep") as sleep:
            with self.assertRaises(main.GeminiRequestFailure) as raised:
                main.generate_content_with_retries(client, "synthetic prompt")

        generate_content.assert_called_once()
        sleep.assert_not_called()
        self.assertEqual(raised.exception.attempts, 1)

    def test_stops_after_three_transient_failures_and_logs_no_prompt(self):
        prompt = "synthetic private prompt"
        generate_content = Mock(
            side_effect=[UpstreamError(504), UpstreamError(504), UpstreamError(504)]
        )
        client = SimpleNamespace(
            models=SimpleNamespace(generate_content=generate_content)
        )
        previous_client = getattr(main.app.state, "gemini_client", None)
        main.app.state.gemini_client = client
        self.addCleanup(setattr, main.app.state, "gemini_client", previous_client)

        with patch("main.time.sleep"), patch("main.random.uniform", return_value=0):
            with self.assertLogs("main", level="WARNING") as captured:
                with self.assertRaises(HTTPException) as raised:
                    main.chat(main.ChatRequest(message=prompt))

        self.assertEqual(raised.exception.status_code, 502)
        self.assertIn("temporarily unavailable", raised.exception.detail)
        self.assertEqual(generate_content.call_count, 3)
        logs = "\n".join(captured.output)
        self.assertNotIn(prompt, logs)
        self.assertNotIn("synthetic upstream failure", logs)

    def test_timeout_is_not_retried_and_is_returned_as_a_safe_error(self):
        prompt = "synthetic private prompt"
        generate_content = Mock(side_effect=TimeoutError("private timeout detail"))
        client = SimpleNamespace(
            models=SimpleNamespace(generate_content=generate_content)
        )
        previous_client = getattr(main.app.state, "gemini_client", None)
        main.app.state.gemini_client = client
        self.addCleanup(setattr, main.app.state, "gemini_client", previous_client)

        with self.assertLogs("main", level="ERROR") as captured:
            with self.assertRaises(HTTPException) as raised:
                main.chat(main.ChatRequest(message=prompt))

        self.assertEqual(raised.exception.status_code, 502)
        self.assertEqual(generate_content.call_count, 1)
        logs = "\n".join(captured.output)
        self.assertNotIn(prompt, logs)
        self.assertNotIn("private timeout detail", logs)


class GeminiLifecycleTests(unittest.TestCase):
    def test_client_disables_sdk_retries_and_uses_configured_timeout(self):
        with patch.object(main, "API_KEY", "synthetic-key"), patch(
            "main.genai.Client"
        ) as constructor:
            main.create_gemini_client()

        options = constructor.call_args.kwargs["http_options"]
        self.assertEqual(options.timeout, main.TIMEOUT_MS)
        self.assertEqual(options.retry_options.attempts, 1)

    def test_lifespan_creates_one_client_and_closes_it(self):
        client = Mock()
        create_client = Mock(return_value=client)

        async def run_lifespan():
            async with main.lifespan(main.app):
                self.assertIs(main.app.state.gemini_client, client)

        with patch.object(main, "API_KEY", "synthetic-key"), patch.object(
            main, "create_gemini_client", create_client
        ):
            asyncio.run(run_lifespan())

        create_client.assert_called_once()
        client.close.assert_called_once()
        self.assertIsNone(main.app.state.gemini_client)


if __name__ == "__main__":
    unittest.main()
