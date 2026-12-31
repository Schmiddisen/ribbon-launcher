# New articles, automatically

Ribbon can fetch new books and articles the moment they reach a folder on your server, or directly
from a phone. While the reader is awake, Ribbon keeps one quiet connection open. The other side
writes a line into it when something is new. While the reader sleeps nothing runs. It catches up when it wakes.

## Set up a server

1. Share a folder over WebDAV and add it in KOReader under "Cloud storage+". Long-press it, open
   "Sync settings", and choose the source and destination folders. Ribbon uses this entry, so there
   is nothing to type into Ribbon.
2. On the same server, run [`server/ribbon_push.py`](../server/ribbon_push.py) for the same folder and
   with the same password:

       RIBBON_PASSWORD=... python3 ribbon_push.py /path/to/books

It needs Python 3.9 or later. Port 8098 has to be reachable from the reader. To limit who can reach
it, pass `--bind` with the server's address at home. [`server/ribbon-push.service`](../server/ribbon-push.service) runs it with systemd.

You no longer need KOReader's own "Sync now". It still works, but it brings back what you deleted.

## What Ribbon does

- It puts new files in the destination folder from step 1. It never deletes anything, on either side.
- It remembers what it had. A book you delete on the reader stays deleted, unless a newer version arrives.
- It never switches Wi-Fi on.
- It checks every file against the password before the file appears in your library.

## Protocol, version 1

Everything is HTTP `GET` on port 8098. The key is the WebDAV password in UTF-8. It is never sent, so
Ribbon can safely ask on a network it doesn't know. The files themselves are not encrypted.

Every request has two headers:

    X-Ribbon-Nonce: 32 random hex digits
    X-Ribbon-Auth:  hex HMAC-SHA256(key, "GET\n" + path as sent + "\n" + nonce)

A wrong signature gets `403`. Every `200` answer proves that the sender knows the key too:

    X-Ribbon-Proof: hex HMAC-SHA256(key, "OK\n" + nonce + "\n" + hex SHA-256 of the body)

| Path | Answer |
| --- | --- |
| `/ribbon/1/list` | `{"files":[{"name":"A.epub","size":123,"modified":1700000000}]}`. `modified` is in seconds. `"waiting":true` in an entry asks for a confirmation |
| `/ribbon/1/file/NAME` | The file, with `Content-Length`. The name is percent-encoded UTF-8 |
| `/ribbon/1/done/NAME` | `204`. Ribbon has this file. Sent only for entries that are `waiting` |
| `/ribbon/1/wait` | Stays open. An empty line at once and then every 50 seconds, `changed` when files were added or changed. The proof covers an empty body |

Ribbon takes a file it never had, or one whose `modified` is newer than the version it had under that
name. A sender that passes files on should keep their `modified`.

**Finding a sender:** Ribbon asks the server from KOReader's settings and the gateway of the current
Wi-Fi, which is the phone when the reader uses its hotspot. A sender can also announce itself with the UDP
broadcast `RIBBON1 8098` to port 8098. Ribbon then connects at once.
