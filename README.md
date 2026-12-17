# PvP Tempo

Client-side Minecraft PvP analytics, POV replay, practice drills, and post-match coaching for **1.20.1 – 26.3** (Fabric, NeoForge, Forge).

Website & Downloads: [pvptempo.com](https://pvptempo.com)  
Discord: [discord.gg/GGhZqAeUzB](https://discord.gg/GGhZqAeUzB)

## Features

- **100% Client-Side & Server-Safe:** Purely passive combat telemetry — zero automation, zero packet modification, zero live in-fight advantages.
- **Post-Match Overview (`;`):** Hit confirm %, exchange W/L, mode-specific tech stats (SpearMace stun slams & swaps, Cart detonations, Crystal pops, Pot timing, W-taps & crits), interactive Fight Timeline, and AI match breakdown.
- **POV Replay & 30s Clips (`F8`):** Watch first-person match replays with Key-Moment Jumps (`First Hit`, `Stun Slam`, `Totem Pop`, `Final Kill`) and export `.mp4` clips.
- **Data & Habits:** Lifetime & per-mode stats, opponent head-to-head records, strafe balance, and estimated tier tracking.
- **Practice Tech & Drills:** Built-in live drills for W-tapping, S-tapping, Hit Selecting, Jump Resetting, Shield Stun, Stun Slam, Instacart, Crystal, and Anchor Bombing.
- **Cosmetics:** Custom capes & 3D kill effects (free Discord cape + `Pulse` kill effect via `/claim-discord <ign>`).

## Building from Source

Requires **Java 21**:

```bash
./gradlew build
```

Output JAR is written to `build/libs/`.

## License

Source-available under **All Rights Reserved** — see [`LICENSE`](LICENSE). You may inspect the source code to verify there is no malicious behavior, but redistribution or derivative builds are not permitted.
