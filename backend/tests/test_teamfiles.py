from test_game import client, key  # noqa: F401  (client is the fixture: it is logged in as the host)

PNG = b"\x89PNG\r\n\x1a\n" + b"0" * 20
OGG = b"OggS" + b"0" * 20


def test_a_file_is_kept_and_given_back_to_the_host_and_the_game(client):
    flag = client.put("/api/game/setup/files", params={"kind": "flag", "name": "C:\\flags\\reds.png"}, content=PNG)
    assert flag.status_code == 200 and flag.json() == {"id": 1, "name": "reds.png", "kind": "flag", "size": len(PNG)}
    cry = client.put("/api/game/setup/files", params={"kind": "war_cry", "name": "cry.ogg"}, content=OGG).json()
    mine = client.get("/api/game/setup/files/1")
    assert mine.content == PNG and mine.headers["content-type"] == "image/png"
    headers = key(client)
    theirs = client.get(f"/api/game/pairing/files/{cry['id']}", headers=headers)
    assert theirs.content == OGG and theirs.headers["content-type"] == "audio/ogg"
    assert client.get("/api/game/pairing/files/1").status_code == 401
    assert client.get("/api/game/pairing/files/99", headers=headers).status_code == 404

    # the team names the file, and the game is told
    teams = [{"name": "Reds", "colour": "red", "flag": flag.json(), "war_cry": cry}]
    saved = client.put("/api/game/setup", json={"teams": teams}).json()["choices"]["teams"][0]
    assert saved["flag"] == {"id": 1, "name": "reds.png"} and saved["anthem"] is None
    assert client.put("/api/game/setup", json={"teams": [{"name": "Reds", "colour": "red", "flag": "reds.png"}]}).status_code == 422


def test_what_is_not_the_right_kind_of_file_is_refused(client):
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=OGG).status_code == 422
    assert client.put("/api/game/setup/files", params={"kind": "anthem", "name": "a.ogg"}, content=PNG).status_code == 422
    assert client.put("/api/game/setup/files", params={"kind": "banner", "name": "a.png"}, content=PNG).status_code == 422
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=PNG + b"0" * 600_000).status_code == 413
    client.post("/api/auth/logout")
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=PNG).status_code == 401
