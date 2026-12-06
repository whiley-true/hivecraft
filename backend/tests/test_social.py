from app import social
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_maps import paired, player

JPEG = b"\xff\xd8\xff\xe0" + b"a photo"
PNG = b"\x89PNG\r\n\x1a\n" + b"a picture"


def test_the_game_hands_over_photos_and_each_player_has_a_reel_of_their_own(client):
    headers = key(client)
    assert client.put("/api/game/pairing/reel/Steve", content=JPEG, headers=headers).status_code == 409  # no world is paired yet
    assert client.post("/api/game/heartbeat", json=WORLD | {"clock": {"day": 3, "time": 2000}}, headers=headers).status_code == 200
    assert client.put("/api/game/pairing/reel/Steve", content=JPEG).status_code == 401  # no key
    first = client.put("/api/game/pairing/reel/Steve", content=JPEG, headers=headers, params={"caption": "  First   night survived ", "filter": "warm", "selfie": True})
    assert first.status_code == 200 and first.json()["status"] == "ok"
    assert client.put("/api/game/pairing/reel/Steve", content=PNG, headers=headers).status_code == 200
    assert client.put("/api/game/pairing/reel/Alex", content=JPEG + b"!", headers=headers).status_code == 200
    assert client.put("/api/game/pairing/reel/not a name", content=JPEG, headers=headers).status_code == 422
    assert client.put("/api/game/pairing/reel/Steve", content=JPEG, headers=headers, params={"filter": "rainbow"}).status_code == 422
    assert client.put("/api/game/pairing/reel/Steve", content=JPEG, headers=headers, params={"caption": "x" * 101}).status_code == 422
    assert client.put("/api/game/pairing/reel/Steve", content=b"not a picture", headers=headers).status_code == 422
    assert client.put("/api/game/pairing/reel/Steve", content=JPEG + b"x" * social.LARGEST, headers=headers).status_code == 413

    steve, alex = player(client, "Steve"), player(client, "Alex")
    mine = steve.get("/api/game/reel").json()
    assert mine["most"] == 200 and [(photo["player"], photo["caption"], photo["filter"], photo["selfie"], photo["day"], photo["time"]) for photo in mine["photos"]] == [
        ("Steve", "", "none", False, 3, 2000), ("Steve", "First night survived", "warm", True, 3, 2000)]  # newest first
    shown = steve.get(f'/api/game/reel/{first.json()["id"]}/picture')
    assert shown.content == JPEG and shown.headers["content-type"] == "image/jpeg"
    assert steve.get(f'/api/game/reel/{mine["photos"][0]["id"]}/picture').headers["content-type"] == "image/png"
    # a reel is its player's own: another player sees nothing of it, whatever they ask for
    assert [photo["player"] for photo in alex.get("/api/game/reel", params={"player": "Steve"}).json()["photos"]] == ["Alex"]
    assert alex.get(f'/api/game/reel/{first.json()["id"]}/picture').status_code == 404
    assert alex.delete(f'/api/game/reel/{first.json()["id"]}').status_code == 404
    # the host sees every player's, or one player's
    assert len(client.get("/api/game/reel").json()["photos"]) == 3
    assert [photo["player"] for photo in client.get("/api/game/reel", params={"player": "alex"}).json()["photos"]] == ["Alex"]
    assert client.get(f'/api/game/reel/{first.json()["id"]}/picture').content == JPEG
    # a player deletes their own; the host any
    assert steve.delete(f'/api/game/reel/{first.json()["id"]}').json() == {"status": "ok"}
    assert steve.get(f'/api/game/reel/{first.json()["id"]}/picture').status_code == 404 and len(steve.get("/api/game/reel").json()["photos"]) == 1
    assert client.delete(f'/api/game/reel/{alex.get("/api/game/reel").json()["photos"][0]["id"]}').status_code == 200
    assert alex.get("/api/game/reel").json()["photos"] == []
    assert client.get("/api/game/reel/999/picture").status_code == 404


def test_a_clip_is_kept_as_a_photo_is_and_played_from_its_frames(client):
    import struct

    headers = paired(client)
    frames = [JPEG + bytes([n]) * (5 + n) for n in range(3)]
    file = b"HCV1" + struct.pack(">BHHH", 10, len(frames), 427, 240) + b"".join(struct.pack(">I", len(frame)) + frame for frame in frames)
    assert [file[a:b] for a, b in social.frames_of(file)] == frames
    assert social.frames_of(file[:-1]) is None and social.frames_of(file + b"x") is None and social.frames_of(JPEG) is None
    assert client.put("/api/game/pairing/reel/Steve", content=file[:-1], headers=headers).status_code == 422  # not a whole clip
    assert client.put("/api/game/pairing/reel/Steve", content=JPEG + b"x" * social.LARGEST, headers=headers).status_code == 413  # a photo this big is too big
    kept = client.put("/api/game/pairing/reel/Steve", content=file, headers=headers, params={"caption": "The chase", "post": True}).json()
    assert kept["posted"] is True
    photo = client.put("/api/game/pairing/reel/Steve", content=JPEG, headers=headers).json()["id"]

    steve, alex = player(client, "Steve"), player(client, "Alex")
    assert [(each["id"], each["video"]) for each in steve.get("/api/game/reel").json()["photos"]] == [(photo, False), (kept["id"], True)]
    poster = steve.get(f'/api/game/reel/{kept["id"]}/picture')
    assert poster.content == frames[0] and poster.headers["content-type"] == "image/jpeg"  # a clip's picture is its first frame
    whole = steve.get(f'/api/game/reel/{kept["id"]}/clip')
    assert whole.content == file and whole.headers["content-type"] == social.CLIP
    assert steve.get(f"/api/game/reel/{photo}/clip").status_code == 404 and alex.get(f'/api/game/reel/{kept["id"]}/clip').status_code == 404
    # posted, anyone logged in plays it
    post = alex.get("/api/game/feed").json()["items"][0]
    assert (post["video"], post["text"]) == (True, "The chase")
    assert alex.get(f'/api/game/feed/{post["id"]}/picture').content == frames[0] and alex.get(f'/api/game/feed/{post["id"]}/clip').content == file
    assert alex.get("/api/game/feed/999/clip").status_code == 404


def test_a_reel_is_full_at_two_hundred_and_is_kept_by_world(client, monkeypatch):
    headers = paired(client)
    monkeypatch.setattr(social, "MOST", 2)
    for _ in range(2):
        assert client.put("/api/game/pairing/reel/Steve", content=JPEG, headers=headers).status_code == 200
    full = client.put("/api/game/pairing/reel/Steve", content=JPEG, headers=headers)
    assert full.status_code == 409 and "delete some" in full.json()["detail"]
    assert client.put("/api/game/pairing/reel/Alex", content=JPEG, headers=headers).status_code == 200  # each reel is counted alone
    assert client.get("/api/game/reel").json()["photos"][0]["day"] is None  # the game had sent no time
