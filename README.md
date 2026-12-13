![Puddles & Stuff](branding/banner.png)

<p align="center">
<a href="https://modrinth.com/user/Teziiy"><img src="https://img.shields.io/badge/Modrinth-Teziiy-1bd96a?style=for-the-badge&logo=modrinth&logoColor=white&labelColor=3a3a3a" alt="Modrinth Teziiy"></a>
<a href="https://www.curseforge.com/minecraft/mc-mods/puddles-stuff"><img src="https://img.shields.io/badge/CurseForge-Download-f16436?style=for-the-badge&logo=curseforge&logoColor=white&labelColor=3a3a3a" alt="CurseForge Download"></a>
<a href="https://github.com/Teziiy/puddles-and-stuff/issues"><img src="https://img.shields.io/badge/Issues-Report%20a%20bug-e5534b?style=for-the-badge&logo=github&logoColor=white&labelColor=3a3a3a" alt="Issues Report a bug"></a>
</p>

A client-side Fabric mod for Minecraft 26.4. Rain leaves real puddles behind: they fill up while it rains, reflect the world around them, ripple and slosh when you walk or jump through them, and slowly dry up afterwards.

![A puddle in a village](gallery/01_noon_puddle.png)

- Puddles of every size that grow in the rain and dry up after it
- Real-time reflections, with streaks of light at night
- Rain ripples, and waves that spill over the edges when you jump in
- Water along walls, drips from roofs and leaves, water running down walls
- Snow and sand patches in snowy and dry biomes, some as 3D mounds
- Settings for every effect (`/puddle settings` or Mod Menu)
- Client-side only: works on any server, including vanilla ones

![Jumping into a puddle](gallery/jump.gif)

## Building

Requires Java 25.

```
./gradlew build
```

The mod jar is written to `build/libs/`.

`./gradlew runClient` starts a test game. `./gradlew runClientGameTest` finds a village, lets it rain and captures the gallery screenshots and GIF frames by itself (the capture code is in `src/gametest` and isn't part of the released mod).

## Licence

[MIT](LICENSE): free to use, change and share, as long as the copyright notice is kept.
