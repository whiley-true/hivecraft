from test_game import client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_teams import TEAMS, beat, player, submit  # Reds: Alex (leader) and Blaze; Blues: Casey

JPEG = b"\xff\xd8\xff\xe0" + b"a photo"


def clock(day):
    return {"day": day, "time": 100}


def photo(client, headers, name, **said):
    answer = client.put(f"/api/game/pairing/reel/{name}", content=JPEG, headers=headers, params=said)
    assert answer.status_code == 200
    return answer.json()


def test_a_player_posts_from_their_reel_and_everyone_reads_the_feed(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    beat(client, headers, clock=clock(3))
    first = photo(client, headers, "Alex", caption="Our first base", filter="warm", selfie=True)["id"]
    assert casey.get("/api/game/feed").json()["items"] == []  # a photo in a reel is nobody else's to see
    assert client.post(f"/api/game/reel/{first}/post").status_code == 403  # the host posts nothing
    assert casey.post(f"/api/game/reel/{first}/post").status_code == 404  # nor another player's photo

    posted = alex.post(f"/api/game/reel/{first}/post").json()
    assert (posted["kind"], posted["player"], posted["team"], posted["team_name"], posted["team_colour"], posted["text"], posted["selfie"], posted["filter"], posted["day"], posted["mine"]) == (
        "post", "Alex", 1, "Reds", "red", "Our first base", True, "warm", 3, True)
    assert alex.post(f"/api/game/reel/{first}/post").status_code == 409  # a photo is posted once
    assert alex.get("/api/game/reel").json()["photos"][0]["posted"] == posted["id"]

    # everyone logged in reads it, with its picture; only its player and the host may delete it
    seen = casey.get("/api/game/feed").json()
    assert seen["reactions"] == ["like", "laugh", "wow", "sad", "fire"] and [(item["id"], item["mine"]) for item in seen["items"]] == [(posted["id"], False)]
    assert casey.get(f'/api/game/feed/{posted["id"]}/picture').content == JPEG and client.get("/api/game/feed").json()["items"][0]["mine"] is True
    assert client.get("/api/game/feed").json()["posting"] is None
    assert casey.get("/api/game/feed/999/picture").status_code == 404

    # a reaction each, changed and taken back
    assert casey.put(f'/api/game/feed/{posted["id"]}/reaction', json={"kind": "fire"}).json() == {"reactions": {"fire": 1}, "my_reaction": "fire"}
    assert blaze.put(f'/api/game/feed/{posted["id"]}/reaction', json={"kind": "fire"}).json()["reactions"] == {"fire": 2}
    assert casey.put(f'/api/game/feed/{posted["id"]}/reaction', json={"kind": "laugh"}).json()["reactions"] == {"fire": 1, "laugh": 1}
    assert casey.put(f'/api/game/feed/{posted["id"]}/reaction', json={"kind": "boo"}).status_code == 422
    assert client.put(f'/api/game/feed/{posted["id"]}/reaction', json={"kind": "like"}).status_code == 403
    assert blaze.put(f'/api/game/feed/{posted["id"]}/reaction', json={"kind": None}).json() == {"reactions": {"laugh": 1}, "my_reaction": None}
    assert casey.get("/api/game/feed").json()["items"][0]["my_reaction"] == "laugh" and alex.get("/api/game/feed").json()["items"][0]["my_reaction"] is None

    # comments: a player deletes their own, the host any
    said = casey.post(f'/api/game/feed/{posted["id"]}/comments', json={"text": "  Nice   walls "}).json()
    assert (said["player"], said["text"], said["day"], said["mine"]) == ("Casey", "Nice walls", 3, True)
    more = blaze.post(f'/api/game/feed/{posted["id"]}/comments', json={"text": "They will not last"}).json()
    assert casey.post(f'/api/game/feed/{posted["id"]}/comments', json={"text": "   "}).status_code == 422
    assert client.post(f'/api/game/feed/{posted["id"]}/comments', json={"text": "Host here"}).status_code == 403
    assert [(each["text"], each["mine"]) for each in alex.get("/api/game/feed").json()["items"][0]["comments"]] == [("Nice walls", False), ("They will not last", False)]
    assert alex.delete(f'/api/game/feed/comments/{said["id"]}').status_code == 403  # not even under their own post
    assert casey.delete(f'/api/game/feed/comments/{said["id"]}').json() == {"status": "ok"}
    assert client.delete(f'/api/game/feed/comments/{more["id"]}').status_code == 200 and client.delete(f'/api/game/feed/comments/{more["id"]}').status_code == 404
    assert alex.get("/api/game/feed").json()["items"][0]["comments"] == []

    # a team's declarations are on the feed too, and the feed can be one team's alone
    assert casey.post("/api/game/declarations", json={"text": "The Blues stand alone"}).json()["status"] == "made"
    second = photo(client, headers, "Casey", post=True)
    assert second["posted"] is True and second["why"] == ""
    everything = alex.get("/api/game/feed").json()["items"]
    assert sorted((item["kind"], item["team"]) for item in everything) == [("declaration", 2), ("post", 1), ("post", 2)]
    assert [item["text"] for item in everything if item["kind"] == "declaration"] == ["The Blues stand alone"]
    assert [(item["kind"], item["team_name"]) for item in alex.get("/api/game/feed", params={"team": 1}).json()["items"]] == [("post", "Reds")]
    assert len(alex.get("/api/game/feed", params={"team": 2}).json()["items"]) == 2
    page = alex.get("/api/game/feed", params={"limit": 2}).json()
    assert len(page["items"]) == 2 and page["more"] is True
    rest = alex.get("/api/game/feed", params={"limit": 2, "before": page["items"][-1]["at"]}).json()
    assert len(rest["items"]) == 1 and rest["more"] is False

    # deleting: another player cannot; its player can, and the photo stays in their reel
    assert casey.delete(f'/api/game/feed/{posted["id"]}').status_code == 403
    assert alex.delete(f'/api/game/feed/{posted["id"]}').json() == {"status": "ok"}
    assert alex.delete(f'/api/game/feed/{posted["id"]}').status_code == 404 and casey.get(f'/api/game/feed/{posted["id"]}/picture').status_code == 404
    assert [(each["id"], each["posted"]) for each in alex.get("/api/game/reel").json()["photos"]] == [(first, None)]
    # the host takes down any; and a photo deleted from its reel takes its post with it
    third = photo(client, headers, "Casey", post=True)["id"]
    assert client.delete(f'/api/game/feed/{casey.get("/api/game/reel").json()["photos"][1]["posted"]}').status_code == 200
    assert casey.delete(f"/api/game/reel/{third}").status_code == 200
    assert [item["kind"] for item in alex.get("/api/game/feed").json()["items"]] == ["declaration"]


def test_a_player_posts_words_alone_with_a_title_and_a_body(client):
    headers = key(client)
    alex, casey = player(client, "Alex"), player(client, "Casey")
    assert alex.post("/api/game/feed", json={"title": "Too soon", "body": "No world yet"}).status_code == 409
    submit(client, player_daily_post_limit=2)
    beat(client, headers, clock=clock(4))
    assert client.post("/api/game/feed", json={"title": "Host", "body": "Says"}).status_code == 403
    for wrong in ({"title": "", "body": "x"}, {"title": "   ", "body": "x"}, {"title": "x" * 81, "body": "x"}, {"title": "x", "body": "x" * 1001}, {"body": "x"}):
        assert alex.post("/api/game/feed", json=wrong).status_code == 422, wrong
    posted = alex.post("/api/game/feed", json={"title": "  Looking for   iron ", "body": "We have wheat.\n\n  Come to   the red tower. "}).json()
    assert (posted["kind"], posted["player"], posted["team_name"], posted["title"], posted["text"], posted["picture"], posted["video"], posted["day"], posted["mine"]) == (
        "post", "Alex", "Reds", "Looking for iron", "We have wheat.\nCome to the red tower.", False, False, 4, True)
    seen = casey.get("/api/game/feed").json()["items"][0]
    assert (seen["id"], seen["title"], seen["mine"]) == (posted["id"], "Looking for iron", False)
    assert casey.get(f'/api/game/feed/{posted["id"]}/picture').status_code == 404 and casey.get(f'/api/game/feed/{posted["id"]}/clip').status_code == 404
    # it is reacted to and commented on as a photo is, and counts as a post for the day
    assert casey.put(f'/api/game/feed/{posted["id"]}/reaction', json={"kind": "like"}).json()["reactions"] == {"like": 1}
    assert casey.post(f'/api/game/feed/{posted["id"]}/comments', json={"text": "We have iron"}).status_code == 200
    assert alex.get("/api/game/feed").json()["posting"]["left_today"] == 1
    assert alex.post("/api/game/feed", json={"title": "Second", "body": "Today's last"}).status_code == 200
    refused = alex.post("/api/game/feed", json={"title": "Third", "body": "Too many"})
    assert refused.status_code == 409 and "for today" in refused.json()["detail"]
    # a photo in the same feed shows beside it, and has a picture
    assert client.put("/api/game/pairing/reel/Casey", content=JPEG, headers=headers, params={"post": True}).json()["posted"] is True
    assert [(item["title"], item["picture"]) for item in alex.get("/api/game/feed").json()["items"]] == [("", True), ("Second", False), ("Looking for iron", False)]
    # its player deletes it, and it still counts; the host stops a player writing as well as posting photos
    assert casey.delete(f'/api/game/feed/{posted["id"]}').status_code == 403 and alex.delete(f'/api/game/feed/{posted["id"]}').status_code == 200
    assert [item["title"] for item in alex.get("/api/game/feed").json()["items"]] == ["", "Second"] and alex.get("/api/game/feed").json()["posting"]["left_today"] == 0
    client.put("/api/game/social/freezes/Casey", json={"days": 1})
    assert "until day 5" in casey.post("/api/game/feed", json={"title": "Stopped", "body": "Cannot"}).json()["detail"]


def test_a_post_may_be_its_title_alone(client):
    headers = key(client)
    alex = player(client, "Alex")
    submit(client, player_daily_post_limit=2)
    beat(client, headers, clock=clock(4))
    for words in ({"title": "Peace"}, {"title": "Peace", "body": " \n "}):
        posted = alex.post("/api/game/feed", json=words)
        assert posted.status_code == 200 and (posted.json()["title"], posted.json()["text"], posted.json()["picture"]) == ("Peace", "", False), words
    assert [(item["title"], item["text"]) for item in alex.get("/api/game/feed").json()["items"]] == [("Peace", ""), ("Peace", "")]


def test_a_player_posts_only_so_many_in_a_day_and_the_host_can_stop_them(client):
    headers = key(client)
    alex, casey = player(client, "Alex"), player(client, "Casey")
    submit(client, player_daily_post_limit=2)
    beat(client, headers)  # the game has sent no time: nothing is counted, and nobody can be stopped
    assert alex.get("/api/game/reel").json()["posting"] == {"daily": 2, "left_today": None, "frozen_until": None}
    assert client.put("/api/game/social/freezes/Alex", json={"days": 2}).status_code == 409
    beat(client, headers, clock=clock(5))
    assert alex.get("/api/game/feed").json()["posting"] == {"daily": 2, "left_today": 2, "frozen_until": None}

    one = photo(client, headers, "Alex", post=True)
    assert one["posted"] is True and alex.get("/api/game/reel").json()["posting"]["left_today"] == 1
    two = photo(client, headers, "Alex")["id"]
    assert alex.post(f"/api/game/reel/{two}/post").status_code == 200
    # a third is kept in the reel and not posted, from the game or from the page; a deleted post still counts
    three = photo(client, headers, "Alex", post=True)
    assert three["posted"] is False and "for today" in three["why"] and len(alex.get("/api/game/reel").json()["photos"]) == 3
    refused = alex.post(f'/api/game/reel/{three["id"]}/post')
    assert refused.status_code == 409 and "for today" in refused.json()["detail"]
    assert alex.delete(f'/api/game/feed/{alex.get("/api/game/reel").json()["photos"][1]["posted"]}').status_code == 200
    assert alex.post(f'/api/game/reel/{three["id"]}/post').status_code == 409
    assert photo(client, headers, "Casey", post=True)["posted"] is True  # each player has their own
    beat(client, headers, clock=clock(6))  # the next day of the world
    assert alex.post(f'/api/game/reel/{three["id"]}/post').status_code == 200

    # the host stops a player for 1 to 7 days of the world; they still react and comment
    assert casey.put("/api/game/social/freezes/Alex", json={"days": 2}).status_code == 403
    assert client.put("/api/game/social/freezes/Alex", json={"days": 8}).status_code == 422 and client.put("/api/game/social/freezes/Alex", json={"days": 0}).status_code == 422
    stopped = client.put("/api/game/social/freezes/Alex", json={"days": 2}).json()
    assert stopped == {"day": 6, "frozen": [{"player": "Alex", "until_day": 8, "days_left": 2}]}
    assert alex.get("/api/game/reel").json()["posting"]["frozen_until"] == 8
    four = photo(client, headers, "Alex", post=True)
    assert four["posted"] is False and "until day 8" in four["why"]
    assert "until day 8" in alex.post(f'/api/game/reel/{four["id"]}/post').json()["detail"]
    post = casey.get("/api/game/feed").json()["items"][0]["id"]
    assert alex.put(f"/api/game/feed/{post}/reaction", json={"kind": "like"}).status_code == 200 and alex.post(f"/api/game/feed/{post}/comments", json={"text": "Still here"}).status_code == 200
    beat(client, headers, clock=clock(7))
    assert client.get("/api/game/social/freezes").json()["frozen"][0]["days_left"] == 1 and alex.post(f'/api/game/reel/{four["id"]}/post').status_code == 409
    beat(client, headers, clock=clock(8))  # the stop has run out
    assert client.get("/api/game/social/freezes").json() == {"day": 8, "frozen": []} and alex.post(f'/api/game/reel/{four["id"]}/post').status_code == 200
    # and the host lifts one early
    client.put("/api/game/social/freezes/Casey", json={"days": 7})
    assert casey.get("/api/game/reel").json()["posting"]["frozen_until"] == 15
    assert client.delete("/api/game/social/freezes/Casey").json()["frozen"] == [] and casey.get("/api/game/reel").json()["posting"]["frozen_until"] is None

    # the host sets how many a day: it counts at once
    client.put("/api/game/settings", json={"values": {"player_daily_post_limit": 0}})
    assert casey.get("/api/game/reel").json()["posting"] == {"daily": 0, "left_today": None, "frozen_until": None}
