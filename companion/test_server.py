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
            self.assertEqual(r.headers["X-Sign"], companion.sign(key or self.s.key, "answer", method, path, date, hashlib.sha256(data).hexdigest()))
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

    def phone(self, method, path, body=b""):
        return self.call(method, "/v1/phone/" + path, body, key=self.s.phone_key)

    def test_phone_sends_weight_to_the_bike(self):
        self.call("PUT", "/v1/state", json.dumps({"riders": json.dumps([{"id": "r1", "name": "Ann", "file": ""}]), "kg_r1": "70.5", "sex_r1": "f"}).encode())
        self.assertEqual(self.phone("GET", "riders")[1], [{"id": "r1", "name": "Ann", "sex": "f", "kg": 70.5}])
        put = lambda rider, kg, at: self.phone("PUT", "weight/" + rider, json.dumps({"kg": kg, "at": at}).encode())[0]
        self.assertEqual([put("r1", 71.2, 2000), put("r1", 69, 1000)], [200, 200])   # the older one arrives late and is ignored
        self.assertEqual(self.call("GET", "/v1/weights")[1], {"r1": {"kg": 71.2, "at": 2000}})
        self.assertEqual([put("r9", 70, 3000), put("r1", 7, 3000), put("r1", float("nan"), 3000), put("r1", 70, 9e15)], [400] * 4)

    def test_phone_reads_the_rides_of_one_rider(self):
        for i, u in ((5, "r1"), (6, "r1"), (7, "r2")):
            self.call("PUT", f"/v1/rides/{i}", self.ride(i, user=u))
        self.call("DELETE", "/v1/rides/6")
        out = self.phone("GET", "rides/r1")[1]
        self.assertEqual(([r[0] for r in out["rides"]], out["deleted"]), ([5], [6]))
        self.assertEqual(self.phone("GET", "ride/5")[1]["w"], [100])
        self.assertEqual([self.phone("GET", p)[0] for p in ("ride/6", "ride/x", "other")], [404] * 3)

    def test_phone_key_opens_nothing_else(self):
        self.assertEqual(self.call("GET", "/v1/export", key=self.s.phone_key)[0], 401)
        self.assertEqual(self.call("DELETE", "/v1/rides/5", key=self.s.phone_key)[0], 401)
        self.assertEqual(self.call("GET", "/v1/phone/riders")[0], 401)

    def test_answers_a_call_from_the_bike_and_nothing_else(self):
        f = companion.make_finder("127.0.0.1", 0, self.s); threading.Thread(target=f.serve_forever, daemon=True).start()
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.settimeout(3); nonce = "0123456789abcdef" * 2
            s.sendto(b"hello", f.server_address); s.sendto(f"switchback? {nonce}".encode(), f.server_address)
            port, sig = s.recv(200).decode().split(" ")
            s.sendto(f"switchback-phone? {nonce}".encode(), f.server_address)
            phone_sig = s.recv(200).decode().split(" ")[1]
        f.shutdown(); f.server_close()
        self.assertEqual(int(port), self.s.server_address[1])
        self.assertEqual(sig, companion.sign(self.s.key, "here", nonce, port))
        self.assertEqual(phone_sig, companion.sign(self.s.phone_key, "here", nonce, port))


if __name__ == "__main__":
    unittest.main()
