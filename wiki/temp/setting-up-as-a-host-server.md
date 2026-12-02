---
title: Setting up as a host (server)
order: 22
category: Wiki pages (temp)
---

# Setting up as a host (server)

This page runs HiveCraft's world on a dedicated server: a program with no game window that stays up
whether or not you are playing. The app and its database run on the same machine. It takes about an hour,
most of it waiting for downloads.

| You want | Read |
| --- | --- |
| To host from your own game instead | [Setting up as a host (PC)](setting-up-as-a-host-pc.md) |
| To join someone else's HiveCraft | [Setting up as a player](setting-up-as-a-player.md) |

> This page is new and has not been followed start to finish yet. The pack has been started on a real
> server once; `run_cli server-setup` has been run and a server has been seen taking its setup and key from the app; joining it and playing on it have not been tried. Expect rough edges, and tell
> whoever shared HiveCraft with you where it went wrong.

There are three parts: the app (steps 1 to 3), the server (steps 4 to 8) and the people (steps 9 to 11).

## What you need

| | |
| --- | --- |
| A machine for the server | Windows or Linux, with 24 GB of memory or more: the server is given 16 GB, and the app and the machine need the rest. With less, give the server less in step 4. It can be the computer you play on. |
| [Docker](https://www.docker.com/products/docker-desktop/) | Runs the app and its database. On Linux, Docker Engine with the Compose plugin. |
| [Git](https://git-scm.com/downloads) and [Python 3](https://www.python.org/downloads/) | Download HiveCraft and run its menu (`run_cli`). |
| [Java 21](https://adoptium.net/temurin/releases/?version=21) | Runs the server. On a computer with Prism and the instance, the one Prism downloaded is found and used. |
| The HiveCraft instance file | The `.zip` players use. The server takes its mods and settings from it. |

You also need the game on your own computer to join the server:
[Setting up as a player](setting-up-as-a-player.md).

## The app

### 1. Start the app

On the server machine, follow steps 1 to 4 of
[Setting up as a host (PC)](setting-up-as-a-host-pc.md): install Docker, download HiveCraft, start it, and
check the home page.

### 2. Open the home page

The app only answers on the machine it runs on, at <http://localhost:8200>.

| The server machine | How to reach the home page |
| --- | --- |
| Has a screen and a browser | Open <http://localhost:8200> on it. |
| Has neither (you reach it over SSH) | From your own computer run `ssh -L 8200:127.0.0.1:8200 you@server`, leave it open, and open <http://localhost:8200> on your computer. |

### 3. Make a pairing key and set up the game

A world only runs while the app is running and paired with it. Without that it is frozen: nobody can move
or mine.

1. On the home page, under **Game**, choose **Make a pairing key**.
2. Copy the key and keep it for step 8. **It is shown once.** If you lose it, choose **Make a new key**.

With no browser at all, this makes a key and prints it:

```
curl -X POST http://127.0.0.1:8200/api/game/key
```

Keep the key to yourself: anyone who has it can pair a world with your app.

Then choose **Set up game** at the top of the page. This is where a game is set up, and the only place: the
world's name and seed, the teams, the rules, the ways to win and the limits. Go through its pages and
choose **Save**. Step 5 hands what you saved to the server.

- Settings marked **before the world** (the seed, where teams spawn, the pregeneration) only have an
  effect on a world that has not been made yet.
- A world that already has a setup keeps it. Saving a new one in the app does not change a game that is
  under way.
- Teams' flags and anthems cannot be set here yet.

## The server

### 4. Point HiveCraft at the instance

The server takes its mods and settings from the instance players use.

1. Find the instance's `minecraft` folder (it may be named `.minecraft`): the one holding `mods`.

   | The server machine | Where it is |
   | --- | --- |
   | Is the computer you play on | In Prism, right-click the instance and choose **Folder**. |
   | Has no game | Unpack the instance `.zip` somewhere on it. |

2. Open `.env` in the HiveCraft folder (step 1 made it) and put that folder after `GAME_DIR=`.

Three more lines there are worth a look before the next step:

| Line | What it is |
| --- | --- |
| `SERVER_DIR` | Where the server goes. Empty means a `server` folder inside the HiveCraft folder. |
| `SERVER_PORT` | The port players join on when no setup from the app says otherwise. `25565` unless something else uses it. |
| `SERVER_MEMORY` | The memory the server may use. `16G` to begin with. On a machine with less than 24 GB, lower it so that at least 6 GB is left over: `8G` on a 16 GB machine, and expect it to be slow with many players. |

### 5. Set up the server

In the HiveCraft folder, run `run_cli server-setup` (Linux: `bash run_cli.sh server-setup`), or choose
**Set up or update the dedicated server** from the `run_cli` menu. It:

- downloads NeoForge and installs the server, which takes a few minutes;
- copies the instance's mods, leaving out the four a server cannot load (Sodium, Iris, More Overlays and
  Freecam; players keep them), and its settings;
- writes the server's memory and a first `server.properties`;
- asks for the pairing key from step 3. With it, it fetches the setup you saved in the app and leaves both
  for the server to take when it starts, and writes the seed, port, difficulty, number of players and
  distances from your setup into `server.properties`. Press Enter to skip this: the server then starts
  unpaired, with no teams or rules, until you run this again or pair it by hand (step 8);
- asks whether you agree to the [Minecraft licence](https://aka.ms/MinecraftEULA). Read it and answer
  `yes`: a server does not start without it.

Run it again whenever the instance changes, such as a new HiveCraft version. It updates the mods and
settings and leaves the world, `server.properties`, the operators and the whitelist alone.

### 6. Choose the server's settings

Step 5 wrote the port, seed, difficulty, number of players and distances from your setup; change those on
the app's **Set up game** page and run step 5 again, not here, or the next run puts them back. The rest is
yours to set in `server.properties` in the server folder:

| Line | Set it to |
| --- | --- |
| `white-list` | `true` to let in only the players you name (step 10). |
| `motd` | The line players see under the server's name in their list. |
| `op-permission-level` | Leave it at `4`: HiveCraft treats a level 4 operator as the host. |

> To move a world you made in your own game onto the server instead, quit it to the title screen and run
> `run_cli server-setup --world "The World's Name"` before the server's first start. It copies that save in
> as the server's world, with the setup it already has. That has not been tried yet.

### 7. Start the server

Run `run_cli server` (Linux: `bash run_cli.sh server`) and wait for a line ending `Done`. The first start makes the world and
takes several minutes. The window it runs in is the server's console: commands are typed there, without a
`/`.

If you gave the key in step 5, the console says the world has taken its setup from
`hivecraft-server.json`, and a few seconds later that the app is paired with this world.

### 8. Check the world is paired

Type `hivecraft app`. It should answer that the app is **paired with this world**. From then on the world
runs whenever both the server and the app are up, and freezes whenever the app is not. It may still be
frozen for another reason: while it is pregenerated, or, with the start type Equal, until every player you
named has been online once.

If you skipped the key in step 5, the world is frozen and unpaired. Pair it by hand, with the key from
step 3:

```
hivecraft pair ABCD-EFGH-JKMN-PQRS
```

That pairs it but brings no setup: for that, run step 5 again with the key before the world is first made.

| `hivecraft app` answers | What to do |
| --- | --- |
| not answering | Start the app. If the server cannot reach `127.0.0.1:8200` (it runs in a container, say), tell it where the app is: `hivecraft app http://address:8200`. |
| does not take this world's key | The key was mistyped, or a new one has been made since. Make a new key and pair again. |
| paired with another world | The app serves one world at a time. Make a new key, which lets go of the other world, and pair again. |

## The people

### 9. Make yourself the host

On a server, the host is the console and any operator of level 4. An operator can change HiveCraft's
settings from **HiveCraft Settings** in the game menu and run the `/hivecraft` commands in chat; everyone
else can only look.

In the console, with your Minecraft name:

```
op YourName
```

Do the same for anyone else who should be able to run the server with you. `deop TheirName` takes it away
again. An operator can do anything to the world, so name only people you trust.

### 10. Let your players in

- **Whitelist.** If you set `white-list=true`, add each player in the console: `whitelist add TheirName`.
- **The port.** Players join at the server's address and `server-port`. If they are outside your network,
  the machine's firewall and your router have to let that port through (TCP).
- **Only the game's port.** Leave the app's port, 8200, closed to the outside: the app has no logins yet,
  and anyone who could reach it could unpair your world.

### 11. Give your players the instance

Send your players the same instance `.zip` you took the mods from, along with
[Setting up as a player](setting-up-as-a-player.md), and the server's address.

## Stopping and starting again

| | How |
| --- | --- |
| Stop the server | Type `stop` in its console. It saves the world first. |
| Start the server | `run_cli server`. It stays paired: the key is kept in the world. |
| Stop or start the app | `run_cli`, as on the [PC page](setting-up-as-a-host-pc.md). The world freezes while the app is down and carries on when it is back. |

## If something goes wrong

| What you see | What to do |
| --- | --- |
| `run_cli server-setup` says Java 21 was not found | Install it from the link under What you need, then run it again. |
| The server stops while loading and names Sodium, Iris, More Overlays or Freecam | One of those four is in the server's `mods`. Delete it there. |
| "You need to agree to the EULA" | Run `run_cli server-setup` again and answer `yes` (step 5). |
| The server runs out of memory or is very slow | Raise `SERVER_MEMORY` in `.env` and run `run_cli server-setup` again, leaving at least 6 GB for the app and the machine. If the machine has no more to give, lower the view distance on the app's Set up game page. |
| Players are frozen and a line above the hotbar mentions the HiveCraft app | Type `hivecraft app` in the console and follow the table under step 8. |
| A player cannot connect | Check the address and port, that the server says `Done`, and that the firewall and router let the port through. |
| A player is told their mods do not match | They need the same instance `.zip` the server's mods came from. |
