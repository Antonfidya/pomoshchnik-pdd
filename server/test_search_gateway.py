import io
import json
import threading
import unittest
from contextlib import contextmanager
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from server import search_gateway as gateway


def cited_reply(url):
    return {"status": "completed", "output": [{"type": "message", "role": "assistant", "content": [{
        "type": "output_text", "text": "Учебный ответ", "annotations": [{
            "type": "url_citation", "url": url, "title": "Учебная ссылка",
        }],
    }]}]}


@contextmanager
def test_server():
    with gateway.HTTPServer(("127.0.0.1", 0), gateway.Handler) as server:
        server.access_code = "test-access-only-1234567890"
        worker = threading.Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            yield f"http://127.0.0.1:{server.server_port}/v1/search", server.access_code
        finally:
            server.shutdown()
            worker.join()


class SearchGatewayTest(unittest.TestCase):
    def test_selects_both_upstreams_with_web_search(self):
        for model in ("gpt-5.4-mini", "deepseek-v4-pro"):
            with self.subTest(model=model), patch.dict(gateway.os.environ, {
                "OPENAI_API_KEY": "synthetic-openai-key", "DEEPSEEK_API_KEY": "synthetic-deepseek-key",
            }), patch.object(gateway, "build_opener") as opener:
                opener.return_value.open.return_value = io.BytesIO(json.dumps(
                    cited_reply("https://publication.pravo.gov.ru/document/test"),
                ).encode())
                result = gateway.search(model, "Учебный запрос", "2026-12-01", "ПДД РФ")
                upstream = opener.return_value.open.call_args.args[0]
                self.assertEqual(upstream.full_url, gateway.MODELS[model][0])
                self.assertEqual(json.loads(upstream.data)["tools"], [{"type": "web_search"}])
                self.assertEqual(result["answer"], "Учебный ответ")

    def test_does_not_render_unverified_or_incomplete_answer(self):
        for url in ("https://publication.pravo.gov.ru.example.org/x", "https://example.org/x", "http://pravo.gov.ru/x"):
            with self.assertRaises(gateway.GatewayError) as error:
                gateway.read_answer(cited_reply(url))
            self.assertEqual(error.exception.status, 422)
        incomplete = cited_reply("https://publication.pravo.gov.ru/document/test")
        incomplete["status"] = "incomplete"
        with self.assertRaises(gateway.GatewayError):
            gateway.read_answer(incomplete)

    def test_normalizes_cyrillic_official_domain_for_android(self):
        source = gateway.read_answer(cited_reply("https://мвд.рф/document/test"))["sources"][0]
        self.assertEqual(source["url"], "https://xn--b1aew.xn--p1ai/document/test")

    def test_http_contract_auth_and_schema_before_upstream(self):
        with test_server() as (endpoint, access_code), patch.object(gateway, "search", return_value={
            "answer": "Учебный ответ", "sources": [{"title": "Документ", "url": "https://pravo.gov.ru/"}],
        }) as search:
            def post(value, token=access_code):
                return urlopen(Request(endpoint, data=json.dumps(value).encode(), headers={
                    "Authorization": "Bearer " + token, "Content-Type": "application/json",
                }, method="POST"), timeout=5)

            with self.assertRaises(HTTPError) as rejected:
                post({"model": "gpt-5.4", "query": "ПДД"}, token="wrong")
            self.assertEqual(rejected.exception.code, 401)
            with self.assertRaises(HTTPError) as invalid:
                post({"model": "gpt-5.4", "query": "ПДД", "date": "2026-02-31"})
            self.assertEqual(invalid.exception.code, 400)
            search.assert_not_called()
            with post({"model": "gpt-5.4", "query": "ПДД", "date": "2026-02-03"}) as reply:
                self.assertEqual(json.load(reply)["answer"], "Учебный ответ")
                self.assertEqual(reply.headers["Cache-Control"], "no-store")
            search.assert_called_once_with("gpt-5.4", "ПДД", "2026-02-03", "")


if __name__ == "__main__":
    unittest.main()
