---
title: Setting up as a host (PC)
order: 20
category: Wiki pages (temp)
---

# Setting up as a host (PC)

The host is the person who runs HiveCraft for everyone else: the app, its database and the world. This
page sets all three up on your own computer, with the world running inside your game: it is up while you
are playing and gone when you quit. It takes about half an hour, most of it waiting for downloads.

| You want | Read |
| --- | --- |
| A world that stays up without your game open | [Setting up as a host (server)](setting-up-as-a-host-server.md) |
| To join someone else's HiveCraft | [Setting up as a player](setting-up-as-a-player.md) |

There are two halves: the app (steps 1 to 6) and the game (steps 7 to 12).

## What you need

| | |
| --- | --- |
| A computer | Windows 10 or 11, macOS or Linux. So far HiveCraft has only been run on Windows. |
| [Docker Desktop](https://www.docker.com/products/docker-desktop/) | Runs the app and its database. On Linux, Docker Engine with the Compose plugin also works. |
| [Git](https://git-scm.com/downloads) | Downloads HiveCraft and, later, its updates. |
| [Python 3](https://www.python.org/downloads/) | Runs HiveCraft's menu (`run_cli`), which starts, stops and backs up the app. On Windows, tick **Add python.exe to PATH** in the installer. |
| [Prism Launcher](https://prismlauncher.org/download/) | Starts the game with HiveCraft's mods. |
| A Minecraft: Java Edition account | The Microsoft account you bought the game with. |
| The HiveCraft instance file | A `.zip` holding the game's mods and settings. |

You do not need to install Node, a database or Java: the first two come inside Docker, and
Prism downloads the Java the game needs.

> HiveCraft has no public download yet, for the app or for the instance file. Until it does, ask whoever
> shared HiveCraft with you for both.

## The app

### 1. Install and start Docker Desktop

Install Docker Desktop, open it, and wait until it says it is running. It has to be running every time
you start HiveCraft.

### 2. Download HiveCraft

Open a terminal in the folder where you want HiveCraft to live and run:

```
git clone <repository address> hivecraft
```

This makes a folder named `hivecraft` holding everything. Put the address you were given in place of
`<repository address>`.

### 3. Start it

| Windows | macOS, Linux |
| --- | --- |
| Open the `hivecraft` folder, double-click `run_cli.cmd` and choose **Start the app** | In a terminal in the `hivecraft` folder, run `bash run_cli.sh start` |

The first start builds the app and takes a few minutes. Later starts take a few seconds.

When it is ready, your browser opens at <http://localhost:8200>.

### 4. Check it works

The home page should read:

- API: ok
- Database: ok

If it does, the app is set up.

### 5. Make a pairing key

A game only runs while the app is running and paired with its world. Without that the world is frozen:
nobody can move or mine, and a line above the hotbar says why. The pairing key is what ties the two
together.

1. On the home page, under **Game**, choose **Make a pairing key**.
2. Copy the key and keep it somewhere safe for the next few steps. **It is shown once.** The app cannot
   show it again; if you lose it, choose **Make a new key** and use that one.

Keep the key to yourself: anyone who has it can pair a world with your app.

### 6. Set up the game

A game is set up in the app, not in Minecraft.

1. Choose **Set up game** at the top of the page.
2. Go through its pages: the world's name and seed, the teams, the rules, the ways to win and the limits.
   On the **Network** page, **Game port** is the port other players join on. Leave it at `25565` unless
   something else uses it.
3. Choose **Save**.

- Settings marked **before the world** (the seed, where teams spawn, the pregeneration) only have an
  effect on a world that has not been made yet.
- A world that already exists keeps the setup it was created with. Saving a new one in the app does not
  change a game that is under way.
- Teams' flags and anthems cannot be set yet.

## The game

### 7. Install Prism Launcher and sign in

1. Install Prism Launcher and open it. The first time, it asks a few questions:
   - **Language:** yours.
   - **Java:** leave the automatic Java download switched on. The game needs Java 21, and Prism then
     fetches it for you.
   - **Memory:** set the maximum to `16384` MiB (16 GB), which is what HiveCraft is played with, if your computer has 24 GB of memory or more. See
     **Memory** below if it has less.
2. Click **Accounts** in the top right, then **Manage Accounts**, then **Add Microsoft**, and sign in with
   your Minecraft account.

### 8. Add the HiveCraft instance

1. Click **Add Instance**.
2. Choose **Import** in the list on the left.
3. Click **Browse**, pick the instance `.zip` you were given, and click **OK**.

Prism unpacks it and `HiveCraft v2` appears in the main window.

The instance is Minecraft 1.21.1 with NeoForge 21.1.265 and about a hundred mods. Do not update the game,
NeoForge or the mods from inside Prism: the versions are chosen to work together.

### 9. Start the game and create the world

1. Double-click `HiveCraft v2`. The first start downloads Minecraft and NeoForge, then loads the mods,
   which takes a few minutes.
2. At the title screen choose **Host Game**.
3. Under **Start a new game**:
   - **App Address** stays `http://127.0.0.1:8200`, the app on this computer.
   - **Pairing Key** is the key from step 5.
4. Choose **New Game from App**. The game fetches what you saved in step 6 and shows it. If a red line
   appears instead, it says what is wrong; hold the mouse over it for more.
5. Read the setup over. To change anything, choose **Back**, change it in the app, **Save**, and choose
   **New Game from App** again. **Open Set up game** opens that page of the app for you.
6. Choose **Create World**. Later, Host Game lists your worlds under **Carry on with a world**.

The world is frozen while it is first made (the line above the hotbar counts up), and then runs for as long
as the app does. If you stop the app, the world freezes until it is back.

| The line above the hotbar says | What to do |
| --- | --- |
| this world is not paired with the HiveCraft app | The world has no key. Open chat and run `/hivecraft pair` followed by the key. |
| the HiveCraft app is not answering | Start the app (step 3). |
| the app does not take this world's pairing key | The key was mistyped, or a new one has been made since. Make a new key on the home page and run `/hivecraft pair` followed by it. |
| the app is paired with another world | The app serves one world at a time. Make a new key on the home page, which lets go of the other world, and run `/hivecraft pair` followed by it. |

`/hivecraft app` in chat says how the link stands at any time. You can run these commands as the host even
if the world was set up with commands off.

### 10. Let your players in

Your world is open to other players from the moment you are in it, on the Game port from step 6.

| Your players are | They join at |
| --- | --- |
| On your home network | Your computer's local address and the port, such as `192.168.1.20:25565`. |
| Somewhere else | Your public address and the port. Your router has to forward that port (TCP) to your computer; how is in the router's own instructions. |

Only the game's port is needed. The app stays on your computer: players cannot open it yet.

### 11. Tell the app where the game is

Backups copy the world out of the game's folder, so the app needs to know where that folder is.

1. In Prism, right-click `HiveCraft v2`, choose **Folder**, and open the `minecraft` folder inside it (on
   macOS and Linux it may be named `.minecraft`). It is the one holding `saves`.
2. Copy that folder's full path.
3. Open the file `.env` in the `hivecraft` folder and put the path after `GAME_DIR=`:

   ```
   GAME_DIR=C:\Users\you\AppData\Roaming\PrismLauncher\instances\HiveCraft-v2\minecraft
   ```

### 12. Give your players the instance

Everyone who joins needs the same mods as you.

1. In Prism, right-click `HiveCraft v2` and choose **Export**, then **Prism Launcher (zip)**.
2. In the list of files, untick `saves`, so your world is not sent with it, and anything else personal to
   you, such as `screenshots`.
3. Save the `.zip` and send it to your players along with
   [Setting up as a player](setting-up-as-a-player.md).

## Memory

The game with HiveCraft's mods needs more memory than plain Minecraft. To change how much it may use, open
Prism's **Settings**, choose **Java**, and set **Maximum memory allocation**.

| Your computer has | Set the maximum to |
| --- | --- |
| 24 GB or more | `16384` MiB: what HiveCraft is played with |
| 16 GB | `8192` MiB |
| 12 GB | `6144` MiB |
| 8 GB | `4096` MiB, and expect it to be slow. Close other programs, and Docker Desktop will compete with the game. |

These are starting points. If the game stutters every few seconds, raise it; leave at least 4 GB for the
rest of the computer.

## Stopping and starting again

| | Windows | macOS, Linux |
| --- | --- | --- |
| Stop the app | `run_cli.cmd`, then **Stop the app** | `bash run_cli.sh stop` |
| Start the app | `run_cli.cmd`, then **Start the app** | `bash run_cli.sh start` |

Stopping keeps everything you have done. Starting again carries on where you left off.

## Getting a new version

In a terminal in the `hivecraft` folder, run `git pull`, then start HiveCraft again. The start rebuilds
whatever changed.

A new version of the instance comes as a new `.zip`. How to move a world across to it has not been written
yet.

## If something goes wrong

| What you see | What to do |
| --- | --- |
| "Docker is not running" | Open Docker Desktop, wait until it says it is running, then start HiveCraft again. |
| The start fails saying a port is already in use | Another program is using port 8200. Open the file `.env` in the `hivecraft` folder, change `APP_PORT=8200` to another number such as `8300`, and start again. HiveCraft is then at that number: <http://localhost:8300>. |
| The page says "The API is not answering" | Wait a few seconds and reload. If it stays, stop HiveCraft and start it again. |
| The home page says "Database: unavailable" | Stop HiveCraft and start it again. |
| The game is frozen and a line above the hotbar says why | See the table under step 9. |
| **New Game from App** says **No answer** | The app is not running, or the App Address is wrong. Start the app and check <http://localhost:8200> opens. |
| It says **The app already has a world** | The app serves one world at a time. Make a new key on the home page, which lets go of the other world, and type that one. |
| It says **No setup is saved in the app yet** | Do step 6, and remember to choose **Save**. |
| **Create World** is greyed out | Something else on your computer is using the Game port. Close it, or change **Game port** in the app (step 6) and choose **New Game from App** again. |
| A player cannot connect | Check they have your address and port right, that you are in the world, and that your firewall and router let the Game Port through. |
| Prism says no compatible Java was found | Open Prism's **Settings**, choose **Java**, switch on the automatic Java download, and start the instance again. |
| The game closes while loading, or Prism reports exit code `-1` | Usually too little memory: see **Memory** above. If it still fails, send whoever shared HiveCraft with you the log Prism shows. |
| Prism will not start the game and asks you to sign in | Add your Microsoft account under **Accounts**, **Manage Accounts**. |
