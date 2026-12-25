# Not Your Friend

When you are alone, something that looks and acts like your friend may come to find you.

- **Server-side.** Only the server needs it. In single player it works too, and then it looks like you.
- **It learns.** While your friend plays, it saves short pieces of what they really do: how they greet you, how they
  react when they get hurt or see a monster, how they dig, how close they stand, how often they jump when they run.
  Later it does the same things in the same situations.
- **It writes.** Ask it something in chat and it answers with what your friend answered to a similar message. Only
  you can see that.
- **It talks**, with Simple Voice Chat, if your friend allowed it (see below).
- **It starts out normal.** Over a few minutes it gets more and more wrong. Then it attacks, or walks off and is gone.
- **When:** every 20 to 60 minutes for each player, once nobody else is within 40 blocks and the real friend is at
  least 60 blocks away. It leaves when someone comes near.
- **You can fight it.** One hit might be an accident between friends. It dies like a player would.
- **Harmless to your world.** It is only shown to the one player and is never really there, so it cannot open, break,
  take or drop anything. Blocks it digs never break. It cannot open doors.

It repeats what people did and said. It does not make up new sentences, and it needs some time together to learn from.

## What is stored

- Movement and public chat, in the server's memory only, until the server restarts. Private messages and commands are
  never stored. Everyone is told when they join.
- `/notyourfriend copy false`: you are not copied, and what was learned is deleted. This is remembered.
- Voices are only recorded for players who type `/notyourfriend voice true`. Groups and whispers are never recorded.
  Clips are deleted when the player leaves.
- What the fake writes is marked in the server log, so nobody can be blamed for it.

## Trying it out

Commands for operators:

- `/notyourfriend test`: a copy of yourself comes to you. The easiest way to see it when you are alone.
- `/notyourfriend spawn <player> <friend>`: a copy of a friend, who must be 60 blocks away.
- `/notyourfriend remove`, `/notyourfriend status`: status also shows what was learned from each player.

Settings: `config/not_your_friend.properties`.

## Building

Needs Java 21; Java 17 is downloaded automatically for Forge.

- Everything: `./gradlew build` (on Windows: `gradlew.bat build`)
- One version: `./gradlew :fabric-1.20.1:build`
- Finished files: `<version>/build/libs/`
