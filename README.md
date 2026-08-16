# SelfOp — Fabric server mod

Lets specific whitelisted players run `/selfop` to op or deop *themselves*, at any
time — including while currently deopped. This solves the usual catch-22 where
op-only commands require you to already be op.

## How it works

- `/selfop` — toggles your own op status. Works for **anyone in the whitelist**,
  regardless of their current op level, because the command is registered with
  no permission requirement; access is checked manually against
  `config/selfop.json`.
- `/selfop-admin add <name>` / `remove <name>` / `list` — manage the whitelist
  in-game. Requires permission level 4 (full op), same as vanilla `/op`.

On first launch the mod creates `config/selfop.json` with a placeholder entry —
edit it to add your real Minecraft username (or run `/selfop-admin add YourName`
once you're opped normally the first time).

```json
{
  "whitelistedNames": ["YourUsername"],
  "whitelistedUuids": []
}
```

## Building

Requires JDK 21 and internet access to Fabric's Maven (this project was written
in a sandbox without internet, so it hasn't been compiled — you'll need to
build it locally).

```bash
cd selfop-fabric
./gradlew build
```

The compiled mod jar will be at `build/libs/selfop-1.0.0.jar`.

Before building, double check the versions in `gradle.properties` against
current values at https://fabricmc.net/develop — Yarn mappings, loader, and
Fabric API version numbers update frequently and the ones here may be stale
by the time you build.

## Installing

1. Install [Fabric Loader](https://fabricmc.net/use/server/) for your target
   Minecraft version on your server.
2. Download the matching [Fabric API](https://modrinth.com/mod/fabric-api) jar
   for that version and drop it in `mods/`.
3. Drop `selfop-1.0.0.jar` into your server's `mods/` folder.
4. Start the server once to generate `config/selfop.json`, stop it, edit the
   file to add your username, then restart.

## Security note

Because `/selfop` bypasses the normal op permission check by design, treat
`config/selfop.json` as sensitive — anyone added to it can grant themselves
full server op at will. Only add names you trust completely.
