---
title: Setting up as a host
order: 20
category: Getting started
---

# Setting up as a host

The host is the person who runs HiveCraft for everyone else: the app, its database and the world. This
page sets all three up on your computer. It takes about half an hour, most of it waiting for downloads.

If you are joining someone else's HiveCraft, you want [Setting up as a player](setting-up-as-a-player.md)
instead.

There are two halves: the app (steps 1 to 4) and the game (steps 5 to 9).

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

## The game

### 5. Install Prism Launcher and sign in

1. Install Prism Launcher and open it. The first time, it asks a few questions:
   - **Language:** yours.
   - **Java:** leave the automatic Java download switched on. The game needs Java 21, and Prism then
     fetches it for you.
   - **Memory:** set the maximum to `8192` MiB if your computer has 16 GB of memory or more. See
     **Memory** below if it has less.
2. Click **Accounts** in the top right, then **Manage Accounts**, then **Add Microsoft**, and sign in with
   your Minecraft account.

### 6. Add the HiveCraft instance

1. Click **Add Instance**.
2. Choose **Import** in the list on the left.
3. Click **Browse**, pick the instance `.zip` you were given, and click **OK**.

Prism unpacks it and `HiveCraft v2` appears in the main window.

The instance is Minecraft 1.21.1 with NeoForge 21.1.265 and about a hundred mods. Do not update the game,
NeoForge or the mods from inside Prism: the versions are chosen to work together.

### 7. Start the game and create the world

1. Double-click `HiveCraft v2`. The first start downloads Minecraft and NeoForge, then loads the mods,
   which takes a few minutes.
2. At the title screen choose **Host Game**.
3. Go through the pages with **Next Page**, setting the world up as you want it, and choose **Create World**
   on the last one. Later, Host Game opens on a **Load** page listing your worlds. HiveCraft sets itself up inside the world each
   time it loads; there is no command to run.

> HiveCraft is single-player for now. Hosting one world for several players needs a dedicated server,
> which does not exist yet; this page will be extended when it does.

### 8. Tell the app where the game is

Backups copy the world out of the game's folder, so the app needs to know where that folder is.

1. In Prism, right-click `HiveCraft v2`, choose **Folder**, and open the `minecraft` folder inside it (on
   macOS and Linux it may be named `.minecraft`). It is the one holding `saves`.
2. Copy that folder's full path.
3. Open the file `.env` in the `hivecraft` folder and put the path after `GAME_DIR=`:

   ```
   GAME_DIR=C:\Users\you\AppData\Roaming\PrismLauncher\instances\HiveCraft-v2\minecraft
   ```

### 9. Give your players the instance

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
| 16 GB or more | `8192` MiB |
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
| Prism says no compatible Java was found | Open Prism's **Settings**, choose **Java**, switch on the automatic Java download, and start the instance again. |
| The game closes while loading, or Prism reports exit code `-1` | Usually too little memory: see **Memory** above. If it still fails, send whoever shared HiveCraft with you the log Prism shows. |
| Prism will not start the game and asks you to sign in | Add your Microsoft account under **Accounts**, **Manage Accounts**. |
