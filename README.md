# Dungeon Explorer: The Lost Temple

A 2D top-down retro adventure puzzle game built in Java. The player explores a procedurally generated ancient jungle temple, collects keys and treasure, unlocks doors, solves switch puzzles, avoids traps, fights monsters, reaches the magical crystal, and escapes before time runs out.

## How to Run

Requirements:

- Java JDK 17 or newer

From the `DungeonExplorer` folder:

```bat
run.bat
```

Or compile and run manually:

```bat
javac -d out src\dungeonexplorer\DungeonExplorer.java
java -cp out dungeonexplorer.DungeonExplorer
```

## Controls

- Move: `WASD` or arrow keys
- Interact: `E`
- Attack: `SPACE`
- Pause: `ESC`
- Save: `S`
- Load: `L`
- Start new game: `ENTER`

## Implemented Features

- Procedural maze-like dungeon generation
- Recursive backtracking maze carving
- Backtracking pathfinding for enemy AI
- Locked doors, keys, traps, treasure, chests, switches, hidden passages, and crystal objective
- Multi-level progression with increasing enemies and hazards
- Final level boss battle
- Fog of war and mini-map
- Health bar, inventory counters, timer, and message log
- Cinematic title/transition screens
- Simple generated sound effects using the Java Audio API
- Local save/load system in `database/savegame.txt`

## Project Structure

```text
DungeonExplorer/
├── src/dungeonexplorer/DungeonExplorer.java
├── assets/
├── images/
├── sounds/
├── maps/
├── database/
├── out/
├── run.bat
└── README.md
```

## Main Modules

- Player module: movement, health, collision, inventory, combat
- Dungeon module: procedural maze generation, tile system, collision, fog of war
- Enemy AI module: recursive backtracking pathfinding and chase behavior
- Puzzle module: switch sequence puzzle and hidden passage activation
- Save system: save/load level, treasure, timer, health, and keys

## Notes

This version uses Java Swing/AWT instead of JavaFX so the game runs without extra dependencies. It is still pure Java and follows the object-oriented module structure requested in the prompt.
