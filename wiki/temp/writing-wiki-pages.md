---
title: Writing wiki pages
order: 90
category: Wiki pages (temp)
---

# Writing wiki pages

Every page of this wiki is a Markdown file in the `wiki/` folder of the HiveCraft repository. The same
files are shown in two places: inside the HiveCraft app, under **Wiki**, and on the HiveCraft website.
Write a page once and it appears in both.

## Add a page

1. Create a file in `wiki/` named in lower case with dashes, ending `.md`: `iron-farm.md`. The name becomes
   the page's address, `/wiki/iron-farm`.
2. Start it with a header between two lines of three dashes:

   ```
   ---
   title: Iron farm
   order: 20
   category: Farms
   ---
   ```

3. Write the page below the header in Markdown, starting with a `# Title` line.

| Header line | What it does |
| --- | --- |
| `title` | The name shown in the list of pages. Without it, the file's name is used. |
| `order` | Where the page sits in the list: lower numbers first. Without it, the page goes last. |
| `category` | The heading the page is listed under. Without it, the page is listed at the top. |

`index.md` is the wiki's front page.

## Link to another page

Link to the other page's file: `[Iron farm](iron-farm.md)`. The app and the website both turn that into
the right address.

## Add a picture

1. Put the picture in `wiki/images/`, named in lower case with dashes: `iron-farm-overview.png`. PNG, JPG,
   GIF and WebP files work.
2. Name it in the page, with a few words describing it for people who cannot see it:

   ```
   ![The finished iron farm from above](images/iron-farm-overview.png)
   ```

Keep pictures small enough to load quickly: a screenshot rarely needs to be wider than 1600 pixels.

## What to avoid

- **HTML.** The app shows it as text rather than running it. Use Markdown.
- **Folders for grouping.** New pages sit directly in `wiki/`; use `category` to group them. A folder is no part of a page's address. `wiki/temp/` holds the pages from before the wiki was begun again (this one too): each is deleted once it has been rewritten as a new page.
- **SVG pictures and pictures from other websites.** Keep every picture as a file in `wiki/images/`.
