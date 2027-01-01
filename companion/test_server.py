import hashlib, http.client, json, pathlib, socket, sys, tempfile, threading, time, unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import server as companion


class CompanionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.s = companion.make_server("127.0.0.1", 0, pathlib.Path(self.tmp.name))
        threading.Thread(target=self.s.serve_forever, daemon=True).start()

    def tearDown(self):
        self.s.shutdown(); self.s.server_close(); self.tmp.cleanup()

    def call(self, method, path, body=b"", key=None, date=None, signed_body=None):
        date = str(int(date or time.time()))
        sig = companion.sign(key or self.s.key, method, path, date, hashlib.sha256(body if signed_body is None else signed_body).hexdigest())
        c = http.client.HTTPConnection("127.0.0.1", self.s.server_address[1], timeout=5)
        c.request(method, path, body, {"X-Date": date, "X-Sign": sig})
        r = c.getresponse(); data = r.read(); c.close()
        if r.status == 200:
            self.assertEqual(r.headers["X-Sign"], companion.sign(self.s.key, "answer", method, path, date, hashlib.sha256(data).hexdigest()))
            return 200, json.loads(data)
        return r.status, None

    ride = staticmethod(lambda i, **k: json.dumps({"id": i, "user": "r1", "w": [100], **k}).encode())

    def test_round_trip_update_and_delete(self):
        self.assertEqual(self.call("PUT", "/v1/rides/5", self.ride(5))[0], 200)
        self.assertEqual(self.call("PUT", "/v1/rides/5", self.ride(5, name="again"))[0], 200)
        self.call("PUT", "/v1/rides/6", self.ride(6)); self.call("DELETE", "/v1/rides/6")
        self.call("PUT", "/v1/state", b'{"user":"r1"}'); self.call("PUT", "/v1/state", b'{"user":"r2"}')
        out = self.call("GET", "/v1/export")[1]
        self.assertEqual([(r["id"], r["name"]) for r in out["rides"]], [(5, "again")])
        self.assertEqual(out["state"], {"user": "r2"})

    def test_refuses_what_is_not_signed_right(self):
        self.assertEqual(self.call("GET", "/v1/export", key=b"wrong")[0], 401)
        self.assertEqual(self.call("GET", "/v1/export", date=time.time() - 9999)[0], 401)
        self.assertEqual(self.call("PUT", "/v1/rides/5", self.ride(5), signed_body=b"other")[0], 401)

    def test_refuses_bad_data(self):
        self.assertEqual(self.call("PUT", "/v1/rides/5", self.ride(7))[0], 400)
        self.assertEqual(self.call("PUT", "/v1/rides/5", b"nonsense")[0], 400)
        self.assertEqual(self.call("PUT", "/v1/state", b"[]")[0], 400)
        self.assertEqual(self.call("GET", "/v1/other")[0], 404)

    def test_answers_a_call_from_the_bike_and_nothing_else(self):
        f = companion.make_finder("127.0.0.1", 0, self.s); threading.Thread(target=f.serve_forever, daemon=True).start()
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.settimeout(3); nonce = "0123456789abcdef" * 2
            s.sendto(b"hello", f.server_address); s.sendto(f"switchback? {nonce}".encode(), f.server_address)
            port, sig = s.recv(200).decode().split(" ")
        f.shutdown(); f.server_close()
        self.assertEqual(int(port), self.s.server_address[1])
        self.assertEqual(sig, companion.sign(self.s.key, "here", nonce, port))


if __name__ == "__main__":
    unittest.main()
