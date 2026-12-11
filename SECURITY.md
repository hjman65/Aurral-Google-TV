# Security

## Reporting a vulnerability

Please don't open a public issue for a security problem. Report it privately instead: on this repository's **Security** tab, choose **Report a vulnerability**. Include what you found, how to reproduce it, and which version of the app and of Aurral you used.

You'll get a reply as soon as possible. Once a fix is released, the report can be published with credit to you if you'd like.

Problems in the Aurral server itself belong to the [Aurral project](https://github.com/lklynet/aurral).

## Supported versions

Only the [latest release](https://github.com/hjman65/Aurral-Google-TV/releases/latest) gets security fixes.

## Verifying a download

Releases are signed with the same key every time, so Android refuses an update signed by anyone else. Each release lists the SHA-256 checksum of `aurral-tv.apk`; to check a download:

```sh
sha256sum aurral-tv.apk          # Linux
shasum -a 256 aurral-tv.apk      # macOS
certutil -hashfile aurral-tv.apk SHA256   # Windows
```

Only download the app from this repository's Releases page.
