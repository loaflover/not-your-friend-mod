# Not Your Friend

When you are alone, something that looks, walks and sounds like your friend may come to find you.

- **Server-side.** Only the server needs it. It needs at least two players online.
- **How it goes:** a copy of a friend, with the same skin, name and gear, retraces a route they really walked. It comes
  closer, stops, and crouches to say hello. After a while it attacks.
- **When:** every 20 to 60 minutes for each player, once nobody else is within 40 blocks and the real friend is at least
  60 blocks away. It vanishes when anyone comes near.
- **You can fight it.** It dies like a player would.
- **Harmless to your world.** It is only shown to the one player and is never really there, so it cannot open, break,
  take or drop anything. It cannot open doors either.

Voices, with Simple Voice Chat installed on the server and by the players:

- Nobody is recorded unless they type `/notyourfriend voice true`. `/notyourfriend voice false` deletes their clips.
- Groups and whispers are never recorded. Clips are kept in memory only, and deleted when the player leaves.

Commands for operators: `/notyourfriend spawn <player> <friend>`, `/notyourfriend remove`, `/notyourfriend status`.
Settings: `config/not_your_friend.properties`.

## Building

Needs Java 21; Java 17 is downloaded automatically for Forge.

- Everything: `./gradlew build` (on Windows: `gradlew.bat build`)
- One version: `./gradlew :fabric-1.20.1:build`
- Finished files: `<version>/build/libs/`
