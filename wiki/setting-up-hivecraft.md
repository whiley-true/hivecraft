---
title: Setting up HiveCraft
order: 20
category: Getting started
---

# Setting up HiveCraft

This page gets the HiveCraft app running on your computer. It takes about fifteen minutes, most of it
waiting for downloads.

It covers the app only. Setting up the game itself (the launcher and the modpack) will get its own page.

## What you need

| | |
| --- | --- |
| A computer | Windows 10 or 11, macOS or Linux. So far HiveCraft has only been run on Windows. |
| [Docker Desktop](https://www.docker.com/products/docker-desktop/) | Runs the app and its database. On Linux, Docker Engine with the Compose plugin also works. |
| [Git](https://git-scm.com/downloads) | Downloads HiveCraft and, later, its updates. |

You do not need to install Python, Node or a database: they come inside Docker.

## 1. Install and start Docker Desktop

Install Docker Desktop, open it, and wait until it says it is running. It has to be running every time
you start HiveCraft.

## 2. Download HiveCraft

Open a terminal in the folder where you want HiveCraft to live and run:

```
git clone <repository address> hivecraft
```

This makes a folder named `hivecraft` holding everything.

> HiveCraft does not have a public address yet. Until it does, ask whoever shared HiveCraft with you for
> the address to put in place of `<repository address>`.

## 3. Start it

| Windows | macOS, Linux |
| --- | --- |
| Open the `hivecraft` folder and double-click `start.cmd` | In a terminal in the `hivecraft` folder, run `bash start.sh` |

The first start builds the app and takes a few minutes. Later starts take a few seconds.

When it is ready, your browser opens at <http://localhost:8200>.

## 4. Check it works

The home page should read:

- API: ok
- Database: ok

If it does, HiveCraft is set up.

## Stopping and starting again

| | Windows | macOS, Linux |
| --- | --- | --- |
| Stop | `stop.cmd` | `bash stop.sh` |
| Start | `start.cmd` | `bash start.sh` |

Stopping keeps everything you have done. Starting again carries on where you left off.

## Getting a new version

In a terminal in the `hivecraft` folder, run `git pull`, then start HiveCraft again. The start rebuilds
whatever changed.

## If something goes wrong

| What you see | What to do |
| --- | --- |
| "Docker is not running" | Open Docker Desktop, wait until it says it is running, then start HiveCraft again. |
| The start fails saying a port is already in use | Another program is using port 8200. Open the file `.env` in the `hivecraft` folder, change `APP_PORT=8200` to another number such as `8300`, and start again. HiveCraft is then at that number: <http://localhost:8300>. |
| The page says "The API is not answering" | Wait a few seconds and reload. If it stays, stop HiveCraft and start it again. |
| The home page says "Database: unavailable" | Stop HiveCraft and start it again. |
