---
title: Setting up as a player
order: 25
category: Wiki pages (temp)
---

# Setting up as a player

This page gets the game running with HiveCraft's mods so you can join a host's world. It takes about
fifteen minutes, most of it waiting for downloads.

You only set up the game. The app and the world run on the host's computer or server; if that is you, see
[Setting up as a host (PC)](setting-up-as-a-host-pc.md) or
[Setting up as a host (server)](setting-up-as-a-host-server.md).

## What you need

| | |
| --- | --- |
| A computer | Windows 10 or 11, macOS or Linux, with 8 GB of memory at the very least, 16 GB to play, and 24 GB or more to give the game the 16 GB it is played with. |
| [Prism Launcher](https://prismlauncher.org/download/) | Starts the game with HiveCraft's mods. |
| A Minecraft: Java Edition account | The Microsoft account you bought the game with. |
| The HiveCraft instance file | A `.zip` holding the game's mods and settings. Your host sends it to you. |

You do not need to install Java, Docker or anything else: Prism downloads the Java the game needs.

## 1. Install Prism Launcher

Install Prism Launcher and open it. The first time, it asks a few questions:

- **Language:** yours.
- **Java:** leave the automatic Java download switched on. The game needs Java 21, and Prism then fetches
  it for you.
- **Memory:** set the maximum to `16384` MiB (16 GB), which is what HiveCraft is played with, if your computer has 24 GB of memory or more. See
  **Memory** below if it has less.

## 2. Sign in

Click **Accounts** in the top right, then **Manage Accounts**, then **Add Microsoft**, and sign in with
your Minecraft account.

## 3. Add the HiveCraft instance

1. Click **Add Instance**.
2. Choose **Import** in the list on the left.
3. Click **Browse**, pick the instance `.zip` your host sent, and click **OK**.

Prism unpacks it and `HiveCraft v2` appears in the main window.

Do not update the game, NeoForge or the mods from inside Prism. Everyone on a server needs the same
versions as the host, and a new version comes from the host as a new `.zip`.

## 4. Start the game

Double-click `HiveCraft v2`. The first start downloads Minecraft and NeoForge, then loads the mods, which
takes a few minutes. Later starts are quicker.

When you reach the title screen, the game is set up.

## 5. Join your host

Your host gives you the game's address, such as `203.0.113.5:25565` or `hive.example.com`. It is the same
whether they host from their own game or on a server.

1. At the title screen choose **Join Game**.
2. Choose **Add Server**, type any name, put the host's address in **Server Address**, and choose **Done**.
3. Select the server in the list and choose **Join Server**.

If your host has a whitelist, they need your Minecraft name before you can join.

When you are in, you may find you cannot move and a line above the hotbar says the game is frozen. That is
the host's to sort out, and the line says what is being waited for:

| The line says | It means |
| --- | --- |
| frozen while the world is made, with a percentage | The world is new and still being generated. It runs when that reaches 100%. |
| frozen until every named player has joined once | The host chose an equal start: nobody moves until everyone they named has been online. |
| anything about the HiveCraft app | The host's app is not running or not paired with the world. Tell them what the line says. |

> The app's own pages, such as your team's view, cannot be opened by players yet: the app has no logins,
> so it only answers on the host's machine. This page will be extended when it does.

## Memory

The game with HiveCraft's mods needs more memory than plain Minecraft. To change how much it may use, open
Prism's **Settings**, choose **Java**, and set **Maximum memory allocation**.

| Your computer has | Set the maximum to |
| --- | --- |
| 24 GB or more | `16384` MiB: what HiveCraft is played with |
| 16 GB | `8192` MiB |
| 12 GB | `6144` MiB |
| 8 GB | `4096` MiB, and expect it to be slow. Close other programs while you play. |

These are starting points. If the game stutters every few seconds, raise it; leave at least 4 GB for the
rest of the computer.

## If something goes wrong

| What you see | What to do |
| --- | --- |
| Prism says no compatible Java was found | Open Prism's **Settings**, choose **Java**, switch on the automatic Java download, and start the instance again. |
| The game closes while loading, or Prism reports exit code `-1` | Usually too little memory: see **Memory** above. If it still fails, send your host the log Prism shows. |
| Prism will not start the game and asks you to sign in | Add your Microsoft account under **Accounts**, **Manage Accounts**. |
| Joining fails with a message about mods or versions | Your instance is not the host's. Ask them for their current `.zip` and import it as a new instance. |
| "Connection refused" or "Connection timed out" | The address or port is wrong, the host's game or server is not running, or their port is not open. Check the address with your host. |
| "You are not white-listed on this server" | Send your host your Minecraft name, exactly as it is spelled. |
| The import fails or the instance has no mods | The `.zip` may have been unpacked on the way. Ask your host for it again and import the `.zip` itself, not a folder from inside it. |
