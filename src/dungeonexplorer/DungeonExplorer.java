package dungeonexplorer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Canvas;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.image.BufferStrategy;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;

import java.util.HashSet;

import java.util.List;

import java.util.Map;

import java.util.Objects;

import java.util.PriorityQueue;

import java.util.Random;

import java.util.Set;



public class DungeonExplorer extends Canvas implements Runnable {
    
    private static final int TILE = 32;
    private static final int VIEW_W = 960;
    private static final int VIEW_H = 640;
    private static final int HUD_H = 72;
    private static final int MAP_W = 35;
    private static final int MAP_H = 25;
    private static final int MAX_LEVEL = 4;
    private static final Path SAVE_PATH = Path.of("database", "savegame.txt");

    private final Input input = new Input();
    private final Sound sound = new Sound();
    private Thread loopThread;
    private boolean running;
    private GameState state = GameState.INTRO;
    private Dungeon dungeon;
    private Player player;
    private final List<Enemy> enemies = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();
    private int level = 1;
    private int treasure = 0;
    private double timeLeft = 180;
    private double transition = 0;
    private String transitionText = "";
    private long lastTime;
    private final Random random = new Random();

    private final List<Particle> particles = new ArrayList<>();
    private final List<FloatingText> floatingTexts = new ArrayList<>();
    private final List<Point> torches = new ArrayList<>();
    private double screenShake = 0;
    private int defeatedEnemies = 0;
    private double totalTimeSpent = 0;
    private boolean showOverlay = false;
    private Tab activeTab = Tab.QUESTS;
    private int mouseX = 0;
    private int mouseY = 0;

    private static final int TILE_W = 60;
    private static final int TILE_H = 30;

    public DungeonExplorer() {
        setPreferredSize(new Dimension(VIEW_W, VIEW_H));
        setBackground(Color.BLACK);
        setFocusable(true);
        addKeyListener(input);

        java.awt.event.MouseAdapter ma = new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                handleMouseClick(e.getX(), e.getY());
            }

            @Override
            public void mouseMoved(java.awt.event.MouseEvent e) {
                mouseX = e.getX();
                mouseY = e.getY();
            }

            @Override
            public void mouseDragged(java.awt.event.MouseEvent e) {
                mouseX = e.getX();
                mouseY = e.getY();
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
    }

    private void handleMouseClick(int x, int y) {
        // Handle mouse click events for UI interactions
        if (state == GameState.PAUSED) {
            // UI interaction handling could be added here
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Dungeon Explorer: The Lost Temple");
            DungeonExplorer game = new DungeonExplorer();
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setResizable(false);
            frame.add(game);
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            game.start();
        });
    }

    private void start() {
        if (running) {
            return;
        }
        running = true;
        loopThread = new Thread(this, "dungeon-loop");
        loopThread.start();
    }

    @Override
    public void run() {
        createBufferStrategy(3);
        lastTime = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            double dt = Math.min(0.033, (now - lastTime) / 1_000_000_000.0);
            lastTime = now;
            update(dt);
            render();
            try {
                Thread.sleep(12);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void update(double dt) {
        if (input.consume(KeyEvent.VK_ESCAPE)) {
            state = state == GameState.PLAYING ? GameState.PAUSED : GameState.PLAYING;
        }
        if (state == GameState.INTRO) {
            // Update title ambient particles:
            if (random.nextDouble() < 0.05) {
                spawnParticle(random.nextDouble() * VIEW_W, VIEW_H + 10, (random.nextDouble() - 0.5) * 15, -random.nextDouble() * 20 - 10, new Color(100, 180, 200, 80), 2 + random.nextInt(3), 4.0 + random.nextDouble() * 2.0, false);
            }
            for (Particle p : particles) {
                p.update(dt);
            }
            particles.removeIf(p -> p.age >= p.maxAge);

            if (input.consume(KeyEvent.VK_ENTER)) {
                newGame();
            }
            if (input.consume(KeyEvent.VK_L)) {
                loadGame();
            }
            return;
        }
        if (state == GameState.GAME_OVER || state == GameState.WIN) {
            if (input.consume(KeyEvent.VK_ENTER)) {
                state = GameState.INTRO;
            }
            return;
        }
        if (state == GameState.PAUSED) {
            if (input.consume(KeyEvent.VK_S)) {
                saveGame();
            }
            if (input.consume(KeyEvent.VK_L)) {
                loadGame();
            }
            return;
        }
        if (transition > 0) {
            transition -= dt;
        }

        timeLeft -= dt;
        totalTimeSpent += dt;
        if (timeLeft <= 0) {
            lose("The temple sealed itself before you escaped.");
        }
        if (screenShake > 0) {
            screenShake = Math.max(0, screenShake - dt * 25);
        }
        player.update(input, dungeon, dt);
        checkTileInteractions();
        for (Enemy enemy : enemies) {
            enemy.update(dungeon, player, dt);
            if (enemy.bounds().intersects(player.bounds())) {
                if (player.invulnerable <= 0) {
                    screenShake = Math.min(15, screenShake + 6);
                    for (int i = 0; i < 10; i++) {
                        double vx = (random.nextDouble() - 0.5) * 80;
                        double vy = (random.nextDouble() - 0.5) * 80;
                        spawnParticle(player.x, player.y, vx, vy, new Color(220, 30, 40), 2 + random.nextInt(3), 0.4 + random.nextDouble() * 0.3);
                    }
                    spawnFloatingText(player.x, player.y - 12, "-" + (enemy.boss ? 2 : 1) + " HP", Color.RED);
                }
                player.hurt(enemy.boss ? 2 : 1);
                sound.hit();
                enemy.bumpAway(player);
                if (player.health <= 0) {
                    lose("You fell in the lost temple.");
                }
            }
        }
        
        // Remove enemies, trigger death particles and statistics:
        for (int i = enemies.size() - 1; i >= 0; i--) {
            Enemy enemy = enemies.get(i);
            if (enemy.health <= 0) {
                defeatedEnemies++;
                for (int j = 0; j < 20; j++) {
                    double vx = (random.nextDouble() - 0.5) * 100;
                    double vy = (random.nextDouble() - 0.5) * 100 - 30;
                    Color pColor = enemy.boss ? new Color(116, 32, 93) : new Color(108, 43, 48);
                    if (random.nextBoolean()) {
                        pColor = Color.LIGHT_GRAY;
                    }
                    spawnParticle(enemy.x, enemy.y, vx, vy, pColor, 3 + random.nextInt(3), 0.5 + random.nextDouble() * 0.5, true);
                }
                enemies.remove(i);
            }
        }

        // Spawn boss particles:
        for (Enemy enemy : enemies) {
            if (enemy.boss && random.nextDouble() < 0.3) {
                double px = enemy.x + (random.nextDouble() - 0.5) * 24;
                double py = enemy.y + (random.nextDouble() - 0.5) * 24;
                spawnParticle(px, py, (random.nextDouble() - 0.5) * 20, -random.nextDouble() * 20, new Color(100, 30, 120), 2 + random.nextInt(3), 0.5 + random.nextDouble() * 0.4, false);
            }
        }

        // Player footstep dust:
        boolean moving = input.isDown(KeyEvent.VK_A) || input.isDown(KeyEvent.VK_LEFT) ||
                         input.isDown(KeyEvent.VK_D) || input.isDown(KeyEvent.VK_RIGHT) ||
                         input.isDown(KeyEvent.VK_W) || input.isDown(KeyEvent.VK_UP) ||
                         input.isDown(KeyEvent.VK_S) || input.isDown(KeyEvent.VK_DOWN);
        if (moving && random.nextDouble() < 0.22) {
            double rx = player.x + (random.nextDouble() - 0.5) * 12;
            double ry = player.y + 10 + (random.nextDouble() - 0.5) * 4;
            spawnParticle(rx, ry, (random.nextDouble() - 0.5) * 15, -random.nextDouble() * 15, new Color(120, 115, 105, 180), 3 + random.nextInt(3), 0.3 + random.nextDouble() * 0.2, false);
        }

        // Torch embers:
        for (Point torch : torches) {
            if (dungeon.visible[torch.y][torch.x]) {
                if (random.nextDouble() < 0.08) {
                    double tx = (torch.x + 0.5) * TILE;
                    double ty = (torch.y + 0.85) * TILE;
                    double vx = (random.nextDouble() - 0.5) * 15;
                    double vy = -random.nextDouble() * 25 - 10;
                    spawnParticle(tx, ty, vx, vy, new Color(255, 120 + random.nextInt(80), 0), 2 + random.nextInt(2), 0.4 + random.nextDouble() * 0.4, false);
                }
            }
        }

        // Crystal magic:
        if (dungeon.visible[dungeon.exit.y][dungeon.exit.x]) {
            if (random.nextDouble() < 0.12) {
                double cx = (dungeon.exit.x + 0.5) * TILE + (random.nextDouble() - 0.5) * 12;
                double cy = (dungeon.exit.y + 0.5) * TILE + (random.nextDouble() - 0.5) * 12;
                spawnParticle(cx, cy, (random.nextDouble() - 0.5) * 10, -random.nextDouble() * 20 - 10, new Color(100, 240, 255), 2 + random.nextInt(3), 0.5 + random.nextDouble() * 0.4, false);
            }
        }

        // Update particles:
        for (Particle p : particles) {
            p.update(dt);
        }
        particles.removeIf(p -> p.age >= p.maxAge);

        // Update floating texts:
        for (FloatingText ft : floatingTexts) {
            ft.update(dt);
        }
        floatingTexts.removeIf(ft -> ft.age >= ft.maxAge);

        revealAroundPlayer();
        if (input.consume(KeyEvent.VK_E)) {
            interact();
        }
        if (input.consume(KeyEvent.VK_SPACE)) {
            attack();
        }
        if (input.consume(KeyEvent.VK_S)) {
            saveGame();
        }
    }

    private void newGame() {
        level = 1;
        treasure = 0;
        timeLeft = 180;
        defeatedEnemies = 0;
        totalTimeSpent = 0;
        buildLevel();
        state = GameState.PLAYING;
        cinematic("Level 1 - The moss-choked entrance");
        sound.chime();
    }

    private void buildLevel() {
        dungeon = Dungeon.generate(MAP_W, MAP_H, level, random.nextLong());
        player = new Player((dungeon.start.x + 0.5) * TILE, (dungeon.start.y + 0.5) * TILE);
        enemies.clear();
        particles.clear();
        floatingTexts.clear();
        torches.clear();
        
        // Scan for wall torches (on walls adjacent to a floor tile below them):
        for (int y = 1; y < MAP_H - 1; y++) {
            for (int x = 1; x < MAP_W - 1; x++) {
                if (dungeon.tile(x, y) == Tile.WALL && dungeon.tile(x, y + 1) == Tile.FLOOR) {
                    if (random.nextDouble() < 0.22) {
                        torches.add(new Point(x, y));
                    }
                }
            }
        }

        int enemyCount = 3 + level * 2;
        for (Point p : dungeon.enemySpawns) {
            if (enemies.size() >= enemyCount) {
                break;
            }
            enemies.add(new Enemy((p.x + 0.5) * TILE, (p.y + 0.5) * TILE, false));
        }
        if (level == MAX_LEVEL) {
            Point p = dungeon.bossSpawn;
            enemies.add(new Enemy((p.x + 0.5) * TILE, (p.y + 0.5) * TILE, true));
        }
        revealAroundPlayer();
    }

    private void checkTileInteractions() {
        int tx = player.tileX();
        int ty = player.tileY();
        Tile tile = dungeon.tile(tx, ty);
        if (tile == Tile.TRAP && player.trapCooldown <= 0) {
            if (player.invulnerable <= 0) {
                screenShake = Math.min(10, screenShake + 4);
                for (int i = 0; i < 8; i++) {
                    double vx = (random.nextDouble() - 0.5) * 60;
                    double vy = -random.nextDouble() * 50 - 10;
                    spawnParticle(player.x, player.y, vx, vy, new Color(200, 30, 40), 2 + random.nextInt(3), 0.4 + random.nextDouble() * 0.2, true);
                }
                spawnFloatingText(player.x, player.y - 12, "-1 HP", Color.RED);
            }
            player.hurt(1);
            player.trapCooldown = 1.0;
            addMessage("Ancient spikes bite through your boots.");
            sound.hit();
        }
        if (tile == Tile.KEY) {
            player.keys++;
            dungeon.set(tx, ty, Tile.FLOOR);
            addMessage("You found a temple key.");
            sound.pickup();
            spawnGoldSparkles(tx, ty);
            spawnFloatingText(player.x, player.y - 12, "+1 Key", new Color(240, 205, 72));
        }
        if (tile == Tile.TREASURE) {
            treasure++;
            dungeon.set(tx, ty, Tile.FLOOR);
            addMessage("Treasure recovered: " + treasure);
            sound.pickup();
            spawnGoldSparkles(tx, ty);
            spawnFloatingText(player.x, player.y - 12, "+1 Relic", new Color(247, 220, 84));
        }
        if (tile == Tile.CRYSTAL) {
            if (level < MAX_LEVEL) {
                spawnCrystalSparkles(tx, ty);
                level++;
                timeLeft += 75;
                buildLevel();
                cinematic("Level " + level + " - Deeper into the lost temple");
            } else if (enemies.stream().noneMatch(e -> e.boss)) {
                spawnCrystalSparkles(tx, ty);
                state = GameState.WIN;
                sound.victory();
            } else {
                addMessage("The crystal is guarded. Defeat the temple boss.");
            }
        }
    }

    private void interact() {
        int px = player.tileX();
        int py = player.tileY();
        for (Direction d : Direction.values()) {
            int tx = px + d.dx;
            int ty = py + d.dy;
            Tile tile = dungeon.tile(tx, ty);
            if (tile == Tile.DOOR) {
                if (player.keys > 0) {
                    player.keys--;
                    dungeon.set(tx, ty, Tile.FLOOR);
                    addMessage("The locked door grinds open.");
                    sound.door();
                    spawnWoodSplinters(tx, ty);
                    spawnFloatingText((tx + 0.5) * TILE, (ty + 0.5) * TILE, "Unlocked", new Color(180, 230, 150));
                } else {
                    addMessage("This door needs a key.");
                    spawnFloatingText((tx + 0.5) * TILE, (ty + 0.5) * TILE, "Locked", new Color(255, 100, 100));
                }
                return;
            }
            if (tile == Tile.SWITCH) {
                if (dungeon.puzzle.press(tx, ty)) {
                    dungeon.openHiddenRoom();
                    addMessage("A secret passage opens in the dark.");
                    sound.chime();
                    spawnCrystalSparkles(tx, ty);
                    spawnFloatingText((tx + 0.5) * TILE, (ty + 0.5) * TILE, "Secret Room!", new Color(74, 247, 195));
                } else {
                    addMessage("Switch " + dungeon.puzzle.progressText() + " clicks into place.");
                    sound.pickup();
                    spawnFloatingText((tx + 0.5) * TILE, (ty + 0.5) * TILE, "Active " + dungeon.puzzle.progressText(), new Color(74, 247, 195));
                }
                return;
            }
            if (tile == Tile.CHEST) {
                player.keys++;
                treasure += 2;
                dungeon.set(tx, ty, Tile.FLOOR);
                addMessage("Chest opened: key and relics found.");
                sound.pickup();
                spawnGoldSparkles(tx, ty);
                spawnFloatingText((tx + 0.5) * TILE, (ty + 0.5) * TILE, "+1 Key  +2 Relics", new Color(247, 220, 84));
                return;
            }
        }
        addMessage("The stones are silent.");
        spawnFloatingText(player.x, player.y - 12, "???", Color.LIGHT_GRAY);
    }

    private void attack() {
        player.swingTimer = 0.25;
        
        int sw = 64;
        int sh = 48;
        int sx = (int) player.x - 32;
        int sy = (int) player.y - 24;
        switch (player.facing) {
            case UP -> { sx = (int) player.x - 32; sy = (int) player.y - 48; sw = 64; sh = 48; }
            case DOWN -> { sx = (int) player.x - 32; sy = (int) player.y; sw = 64; sh = 48; }
            case LEFT -> { sx = (int) player.x - 48; sy = (int) player.y - 32; sw = 48; sh = 64; }
            case RIGHT -> { sx = (int) player.x; sy = (int) player.y - 32; sw = 48; sh = 64; }
        }
        Rectangle swingRect = new Rectangle(sx, sy, sw, sh);

        boolean hit = false;
        for (Enemy enemy : enemies) {
            if (swingRect.intersects(enemy.bounds())) {
                enemy.health--;
                enemy.bumpAway(player);
                hit = true;
                
                for (int i = 0; i < 15; i++) {
                    double vx = (random.nextDouble() - 0.5) * 120;
                    double vy = (random.nextDouble() - 0.5) * 120;
                    Color pColor = enemy.boss ? new Color(180, 50, 200) : new Color(200, 50, 60);
                    if (random.nextBoolean()) {
                        pColor = Color.WHITE;
                    }
                    spawnParticle(enemy.x, enemy.y, vx, vy, pColor, 2 + random.nextInt(3), 0.3 + random.nextDouble() * 0.3);
                }
                
                spawnFloatingText(enemy.x, enemy.y - 12, "-1 HP", enemy.boss ? new Color(255, 100, 255) : Color.RED);
            }
        }
        if (hit) {
            addMessage("Blade sparks against cursed bone.");
            sound.hit();
            screenShake = Math.min(10, screenShake + 4);
        } else {
            sound.tone(350, 50);
        }
    }

    private void revealAroundPlayer() {
        int px = player.tileX();
        int py = player.tileY();
        int radius = 5;
        for (int y = py - radius; y <= py + radius; y++) {
            for (int x = px - radius; x <= px + radius; x++) {
                if (dungeon.inBounds(x, y) && Point.distance(px, py, x, y) <= radius + 0.4) {
                    dungeon.visible[y][x] = true;
                    dungeon.seen[y][x] = true;
                }
            }
        }
    }

    private void cinematic(String text) {
        transition = 2.5;
        transitionText = text;
        addMessage(text);
    }

    private void lose(String text) {
        state = GameState.GAME_OVER;
        transitionText = text;
        sound.hit();
    }

    private void addMessage(String text) {
        messages.add(text);
        while (messages.size() > 4) {
            messages.remove(0);
        }
    }

    private void saveGame() {
        try {
            Files.createDirectories(SAVE_PATH.getParent());
            try (BufferedWriter writer = Files.newBufferedWriter(SAVE_PATH)) {
                writer.write(level + "," + treasure + "," + (int) timeLeft + "," + player.health + "," + player.keys);
            }
            addMessage("Progress saved.");
            sound.chime();
        } catch (IOException ex) {
            addMessage("Save failed: " + ex.getMessage());
        }
    }

    private void loadGame() {
        if (!Files.exists(SAVE_PATH)) {
            addMessage("No save file found.");
            state = GameState.INTRO;
            return;
        }
        try (BufferedReader reader = Files.newBufferedReader(SAVE_PATH)) {
            String[] parts = reader.readLine().split(",");
            level = Integer.parseInt(parts[0]);
            treasure = Integer.parseInt(parts[1]);
            timeLeft = Integer.parseInt(parts[2]);
            buildLevel();
            player.health = Integer.parseInt(parts[3]);
            player.keys = Integer.parseInt(parts[4]);
            state = GameState.PLAYING;
            cinematic("Loaded save - Level " + level);
        } catch (IOException | RuntimeException ex) {
            state = GameState.INTRO;
            addMessage("Load failed: " + ex.getMessage());
        }
    }

    private void render() {
        BufferStrategy bs = getBufferStrategy();
        Graphics2D g = (Graphics2D) bs.getDrawGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setColor(new Color(7, 9, 13));
        g.fillRect(0, 0, VIEW_W, VIEW_H);
        if (state == GameState.INTRO) {
            drawIntro(g);
        } else if (state == GameState.GAME_OVER) {
            drawEnd(g, "GAME OVER", transitionText);
        } else if (state == GameState.WIN) {
            drawEnd(g, "CRYSTAL CLAIMED", "You escaped with the heart of the lost temple.");
        } else {
            drawWorld(g);
            drawHud(g);
            if (state == GameState.PAUSED) {
                drawPause(g);
            }
            if (transition > 0) {
                drawTransition(g);
            }
        }
        g.dispose();
        bs.show();
    }

    private void drawIntro(Graphics2D g) {
        drawStoneBackdrop(g, true);
        
        for (Particle p : particles) {
            p.draw(g, 0, 0);
        }
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        
        g.setFont(new Font("Monospaced", Font.BOLD, 54));
        center(g, "Dungeon Explorer", 163, new Color(40, 25, 5));
        
        java.awt.GradientPaint titleGrad = new java.awt.GradientPaint(
            0, 100, new Color(250, 220, 110),
            0, 180, new Color(220, 120, 30)
        );
        g.setPaint(titleGrad);
        FontMetrics fm = g.getFontMetrics();
        String titleStr = "Dungeon Explorer";
        g.drawString(titleStr, (VIEW_W - fm.stringWidth(titleStr)) / 2, 160);
        g.setPaint(null);
        
        g.setFont(new Font("Monospaced", Font.BOLD, 28));
        center(g, "The Lost Temple", 210, new Color(110, 235, 178));
        
        g.setColor(new Color(185, 140, 45, 150));
        g.drawRect(80, 250, VIEW_W - 160, 220);
        g.setColor(new Color(245, 215, 80, 50));
        g.drawRect(82, 252, VIEW_W - 164, 216);
        
        g.setFont(new Font("Monospaced", Font.PLAIN, 17));
        center(g, "A jungle ruin hides a crystal with impossible power.", 290, Color.LIGHT_GRAY);
        center(g, "Find keys, solve switches, defeat monsters, and escape before the temple seals.", 325, Color.LIGHT_GRAY);
        
        int pulse = 170 + (int)(Math.sin(System.currentTimeMillis() * 0.005) * 85);
        g.setFont(new Font("Monospaced", Font.BOLD, 20));
        center(g, "ENTER: Start Expedition     L: Load Save", 395, new Color(255, 225, 150, pulse));
        
        g.setFont(new Font("Monospaced", Font.PLAIN, 15));
        center(g, "WASD/Arrows: Move   E: Interact   SPACE: Attack   ESC: Pause", 435, new Color(160, 200, 215));
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    }

    private void drawWorld(Graphics2D g) {
        int shakeX = 0;
        int shakeY = 0;
        if (screenShake > 0) {
            shakeX = (int) ((random.nextDouble() - 0.5) * screenShake * 2);
            shakeY = (int) ((random.nextDouble() - 0.5) * screenShake * 2);
        }
        int camX = clamp((int) player.x - VIEW_W / 2, 0, MAP_W * TILE - VIEW_W) + shakeX;
        int camY = clamp((int) player.y - (VIEW_H - HUD_H) / 2, 0, MAP_H * TILE - (VIEW_H - HUD_H)) + shakeY;
        dungeon.clearVisibility();
        revealAroundPlayer();
        
        for (int y = 0; y < MAP_H; y++) {
            for (int x = 0; x < MAP_W; x++) {
                if (!dungeon.seen[y][x]) {
                    continue;
                }
                drawTile(g, dungeon.tile(x, y), x, y, x * TILE - camX, y * TILE - camY, dungeon.visible[y][x]);
            }
        }
        for (Enemy enemy : enemies) {
            if (dungeon.visible[enemy.tileY()][enemy.tileX()]) {
                enemy.draw(g, camX, camY);
            }
        }
        player.draw(g, camX, camY);
        
        for (Particle p : particles) {
            p.draw(g, camX, camY);
        }

        for (FloatingText ft : floatingTexts) {
            ft.draw(g, camX, camY);
        }
        
        drawDarkness(g, camX, camY);
    }

    private void drawTile(Graphics2D g, Tile tile, int tx, int ty, int sx, int sy, boolean lit) {
        if (tile != Tile.WALL && tile != Tile.DOOR && tile != Tile.HIDDEN) {
            Color floorColor = lit ? new Color(48, 52, 54) : new Color(22, 24, 25);
            g.setColor(floorColor);
            g.fillRect(sx, sy, TILE, TILE);
            
            g.setColor(lit ? new Color(58, 62, 65) : new Color(27, 29, 30));
            g.drawLine(sx, sy + TILE - 1, sx + TILE, sy + TILE - 1);
            g.drawLine(sx + TILE - 1, sy, sx + TILE - 1, sy + TILE);
            
            int hash = (tx * 73 + ty * 37) & 0xFF;
            if ((hash & 1) == 0) {
                g.setColor(lit ? new Color(42, 45, 47) : new Color(18, 19, 20));
                g.fillRect(sx + (hash % 16) + 4, sy + ((hash >> 4) % 16) + 4, 2, 2);
            }
        }

        switch (tile) {
            case WALL -> {
                Color blockColor = lit ? new Color(74, 82, 90) : new Color(32, 35, 39);
                g.setColor(blockColor);
                g.fillRect(sx, sy, TILE, TILE);
                
                g.setColor(lit ? new Color(110, 120, 130) : new Color(46, 50, 55));
                g.fillRect(sx, sy, TILE, 4);
                g.fillRect(sx, sy, 4, TILE);
                
                g.setColor(lit ? new Color(48, 53, 58) : new Color(20, 22, 24));
                g.fillRect(sx, sy + TILE - 4, TILE, 4);
                g.fillRect(sx + TILE - 4, sy, 4, TILE);
                
                g.setColor(lit ? new Color(56, 62, 68) : new Color(24, 26, 29));
                g.drawRect(sx + 4, sy + 4, TILE - 8, TILE - 8);
                
                if (torches.contains(new Point(tx, ty))) {
                    g.setColor(lit ? new Color(80, 80, 80) : new Color(35, 35, 35));
                    g.fillRect(sx + 14, sy + 18, 4, 8);
                    g.setColor(lit ? new Color(110, 80, 40) : new Color(50, 35, 18));
                    g.fillRect(sx + 13, sy + 13, 6, 5);
                    
                    int frame = (int) (System.currentTimeMillis() * 0.007) % 3;
                    g.setColor(new Color(255, 140 + frame * 30, 0));
                    int[] fx = {sx + 13, sx + 19, sx + 16};
                    int[] fy = {sy + 13, sy + 13, sy + 4 - frame * 2};
                    g.fillPolygon(fx, fy, 3);
                    g.setColor(Color.YELLOW);
                    g.fillRect(sx + 15, sy + 10, 2, 3);
                }
            }
            case DOOR -> {
                Color wood = lit ? new Color(130, 80, 40) : new Color(60, 36, 18);
                g.setColor(wood);
                g.fillRect(sx, sy, TILE, TILE);
                
                g.setColor(lit ? new Color(90, 50, 20) : new Color(40, 22, 9));
                g.drawLine(sx + 8, sy, sx + 8, sy + TILE);
                g.drawLine(sx + 16, sy, sx + 16, sy + TILE);
                g.drawLine(sx + 24, sy, sx + 24, sy + TILE);
                
                g.setColor(lit ? new Color(70, 75, 82) : new Color(30, 32, 35));
                g.drawRect(sx + 1, sy + 1, TILE - 3, TILE - 3);
                g.fillRect(sx, sy, TILE, 3);
                g.fillRect(sx, sy + TILE - 3, TILE, 3);
                
                g.setColor(lit ? new Color(240, 190, 60) : new Color(120, 95, 30));
                g.fillRect(sx + 12, sy + 12, 8, 8);
                g.setColor(Color.BLACK);
                g.fillOval(sx + 15, sy + 15, 3, 3);
                g.drawLine(sx + 16, sy + 16, sx + 16, sy + 19);
            }
            case TRAP -> {
                g.setColor(lit ? new Color(75, 70, 70) : new Color(30, 28, 28));
                g.drawRect(sx + 4, sy + 4, TILE - 8, TILE - 8);
                
                g.setColor(lit ? new Color(175, 180, 185) : new Color(70, 72, 74));
                int[] spikeX = {sx + 7, sx + 12, sx + 16, sx + 21, sx + 25};
                int[] spikeY = {sy + 24, sy + 25, sy + 23, sy + 25, sy + 24};
                for (int i = 0; i < spikeX.length; i++) {
                    g.drawLine(spikeX[i], spikeY[i], spikeX[i] + 1, spikeY[i] - 12);
                    g.drawLine(spikeX[i] - 1, spikeY[i], spikeX[i] + 1, spikeY[i] - 12);
                }
                
                g.setColor(lit ? new Color(140, 30, 30, 180) : new Color(60, 15, 15, 120));
                g.fillRect(sx + 10, sy + 21, 3, 2);
                g.fillRect(sx + 20, sy + 22, 2, 2);
            }
            case KEY -> {
                if (lit) {
                    g.setColor(new Color(240, 205, 72, 45));
                    g.fillOval(sx + 6, sy + 6, 20, 20);
                }
                g.setColor(new Color(245, 215, 80));
                g.fillOval(sx + 10, sy + 10, 8, 8);
                g.fillRect(sx + 16, sy + 13, 9, 3);
                g.fillRect(sx + 21, sy + 16, 2, 4);
                g.fillRect(sx + 24, sy + 16, 2, 4);
            }
            case TREASURE -> {
                g.setColor(new Color(235, 185, 55));
                g.fillOval(sx + 8, sy + 14, 16, 12);
                g.setColor(new Color(255, 220, 80));
                g.fillOval(sx + 12, sy + 11, 10, 10);
                
                g.setColor(new Color(255, 80, 100));
                g.fillRect(sx + 9, sy + 16, 3, 3);
                g.setColor(new Color(80, 220, 255));
                g.fillRect(sx + 17, sy + 12, 3, 3);
            }
            case CHEST -> {
                g.setColor(new Color(110, 70, 30));
                g.fillRect(sx + 6, sy + 10, 20, 16);
                g.setColor(new Color(130, 85, 40));
                g.fillRect(sx + 6, sy + 8, 20, 4);
                g.setColor(new Color(50, 50, 50));
                g.fillRect(sx + 8, sy + 8, 3, 18);
                g.fillRect(sx + 21, sy + 8, 3, 18);
                g.setColor(new Color(240, 195, 60));
                g.fillRect(sx + 14, sy + 13, 4, 5);
            }
            case SWITCH -> {
                g.setColor(lit ? new Color(60, 65, 70) : new Color(28, 30, 32));
                g.fillRect(sx + 6, sy + 6, 20, 20);
                
                boolean pressed = false;
                for (int i = 0; i < dungeon.puzzle.index; i++) {
                    if (i < dungeon.puzzle.sequence.size()) {
                        Point p = dungeon.puzzle.sequence.get(i);
                        if (p.x == tx && p.y == ty) {
                            pressed = true;
                            break;
                        }
                    }
                }
                if (pressed) {
                    g.setColor(new Color(50, 230, 120));
                    g.fillRect(sx + 11, sy + 11, 10, 10);
                    g.setColor(Color.WHITE);
                    g.fillRect(sx + 13, sy + 13, 6, 6);
                } else {
                    g.setColor(new Color(180, 40, 50));
                    g.fillRect(sx + 12, sy + 12, 8, 8);
                }
            }
            case CRYSTAL -> {
                double bob = Math.sin(System.currentTimeMillis() * 0.005) * 4;
                int cy = sy + (int) bob;
                
                if (lit) {
                    int glowAlpha = 50 + (int) (Math.sin(System.currentTimeMillis() * 0.01) * 20);
                    g.setColor(new Color(88, 235, 255, glowAlpha));
                    g.fillOval(sx + 2, cy + 2, 28, 28);
                }
                
                g.setColor(new Color(88, 235, 255));
                int[] xs = {sx + 16, sx + 26, sx + 16, sx + 6};
                int[] ys = {cy + 4, cy + 16, cy + 28, cy + 16};
                g.fillPolygon(xs, ys, 4);
                
                g.setColor(Color.WHITE);
                g.drawLine(sx + 16, cy + 4, sx + 16, cy + 28);
                g.drawPolygon(xs, ys, 4);
                
                double angle = System.currentTimeMillis() * 0.003;
                int sh1x = sx + 16 + (int)(Math.cos(angle) * 11);
                int sh1y = cy + 16 + (int)(Math.sin(angle) * 6);
                int sh2x = sx + 16 - (int)(Math.cos(angle) * 11);
                int sh2y = cy + 16 - (int)(Math.sin(angle) * 6);
                
                g.setColor(new Color(180, 245, 255));
                g.fillRect(sh1x - 2, sh1y - 2, 4, 4);
                g.fillRect(sh2x - 2, sh2y - 2, 4, 4);
            }
            case HIDDEN -> {
                g.setColor(new Color(18, 20, 24));
                g.fillRect(sx, sy, TILE, TILE);
            }
            default -> {}
        }
    }

    private void drawHud(Graphics2D g) {
        int y = VIEW_H - HUD_H;
        g.setColor(new Color(10, 12, 15));
        g.fillRect(0, y, VIEW_W, HUD_H);
        
        g.setColor(new Color(185, 140, 45));
        g.fillRect(0, y, VIEW_W, 3);
        g.setColor(new Color(245, 215, 80));
        g.fillRect(0, y + 1, VIEW_W, 1);
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setFont(new Font("Monospaced", Font.BOLD, 15));
        
        g.setColor(new Color(185, 140, 45, 100));
        g.drawRect(8, y + 8, 495, HUD_H - 16);
        
        drawTextWithShadow(g, "HP", 18, y + 23, Color.WHITE);
        for (int i = 0; i < player.maxHealth; i++) {
            drawHeart(g, 42 + i * 18, y + 11, i < player.health);
        }
        
        g.setColor(new Color(245, 215, 80));
        g.drawOval(18, y + 43, 6, 6);
        g.fillRect(23, y + 45, 6, 2);
        g.fillRect(27, y + 47, 1, 2);
        drawTextWithShadow(g, "Keys " + player.keys, 32, y + 54, new Color(240, 205, 72));
        
        g.setColor(new Color(255, 80, 100));
        int[] rx = {126, 131, 131, 126, 123};
        int[] ry = {y + 44, y + 48, y + 51, y + 53, y + 48};
        g.fillPolygon(rx, ry, 5);
        drawTextWithShadow(g, "Treasure " + treasure, 138, y + 54, new Color(237, 184, 80));
        
        g.setColor(new Color(172, 225, 238));
        g.drawRect(290, y + 43, 6, 9);
        g.drawLine(290, y + 43, 296, y + 52);
        g.drawLine(296, y + 43, 290, y + 52);
        Color timeColor = timeLeft < 30 ? new Color(255, 87, 87) : new Color(172, 225, 238);
        drawTextWithShadow(g, "Time " + (int) timeLeft + "s", 302, y + 54, timeColor);
        
        g.setColor(new Color(182, 224, 163));
        g.drawRect(410, y + 44, 8, 8);
        g.drawLine(414, y + 44, 414, y + 52);
        drawTextWithShadow(g, "Level " + level + "/" + MAX_LEVEL, 424, y + 54, new Color(182, 224, 163));
        
        g.setColor(new Color(185, 140, 45, 100));
        g.drawRect(510, y + 8, 295, HUD_H - 16);
        
        g.setFont(new Font("Monospaced", Font.BOLD, 12));
        for (int i = 0; i < messages.size(); i++) {
            int opacity = 255 - i * 55;
            if (opacity < 60) opacity = 60;
            Color mColor = new Color(190, 210, 180, opacity);
            String msg = messages.get(messages.size() - 1 - i);
            g.setColor(new Color(0, 0, 0, opacity * 3 / 4));
            g.drawString(msg, 521, y + 19 + i * 14 + 1);
            g.setColor(mColor);
            g.drawString(msg, 520, y + 19 + i * 14);
        }
        
        int mx = VIEW_W - 145;
        int my = y + 11;
        drawMiniMap(g, mx, my);
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    }

    private void drawHeart(Graphics2D g, int x, int y, boolean full) {
        if (full) {
            g.setColor(new Color(225, 45, 65));
            g.fillRect(x + 2, y + 1, 3, 2);
            g.fillRect(x + 8, y + 1, 3, 2);
            g.fillRect(x + 1, y + 3, 11, 3);
            g.fillRect(x + 2, y + 6, 9, 2);
            g.fillRect(x + 3, y + 8, 7, 2);
            g.fillRect(x + 4, y + 10, 5, 2);
            g.fillRect(x + 5, y + 12, 3, 1);
            g.fillRect(x + 6, y + 13, 1, 1);

            g.setColor(new Color(255, 180, 190));
            g.fillRect(x + 3, y + 2, 1, 1);
            g.fillRect(x + 2, y + 4, 2, 1);

            g.setColor(new Color(35, 5, 10));
            g.drawPolyline(
                new int[]{x + 2, x + 5, x + 6, x + 7, x + 10, x + 12, x + 12, x + 6, x + 0, x + 0, x + 2},
                new int[]{y + 0, y + 0, y + 2, y + 0, y + 0,  y + 2,  y + 5,  y + 14, y + 5,  y + 2,  y + 0},
                11
            );
        } else {
            g.setColor(new Color(30, 35, 40));
            g.fillRect(x + 1, y + 1, 11, 11);
            
            g.setColor(new Color(80, 85, 90));
            g.drawPolyline(
                new int[]{x + 2, x + 5, x + 6, x + 7, x + 10, x + 12, x + 12, x + 6, x + 0, x + 0, x + 2},
                new int[]{y + 0, y + 0, y + 2, y + 0, y + 0,  y + 2,  y + 5,  y + 14, y + 5,  y + 2,  y + 0},
                11
            );
        }
    }

    private void drawTextWithShadow(Graphics2D g, String text, int tx, int ty, Color color) {
        g.setColor(new Color(0, 0, 0, 220));
        g.drawString(text, tx + 1, ty + 1);
        g.setColor(color);
        g.drawString(text, tx, ty);
    }

    private void drawMiniMap(Graphics2D g, int ox, int oy) {
        int s = 2;
        g.setColor(new Color(5, 6, 8));
        g.fillRect(ox - 4, oy - 4, MAP_W * s + 8, MAP_H * s + 8);
        
        g.setColor(new Color(185, 140, 45));
        g.drawRect(ox - 3, oy - 3, MAP_W * s + 5, MAP_H * s + 5);
        g.setColor(new Color(56, 62, 69));
        g.drawRect(ox - 4, oy - 4, MAP_W * s + 7, MAP_H * s + 7);
        
        for (int y = 0; y < MAP_H; y++) {
            for (int x = 0; x < MAP_W; x++) {
                if (!dungeon.seen[y][x]) {
                    continue;
                }
                g.setColor(dungeon.tile(x, y) == Tile.WALL ? new Color(62, 67, 72) : new Color(69, 116, 93));
                g.fillRect(ox + x * s, oy + y * s, s, s);
            }
        }
        g.setColor(new Color(255, 235, 118));
        g.fillRect(ox + player.tileX() * s, oy + player.tileY() * s, s, s);
        
        g.setColor(new Color(0, 255, 0, 15));
        for (int sy = oy; sy < oy + MAP_H * s; sy += 3) {
            g.drawLine(ox, sy, ox + MAP_W * s, sy);
        }
    }

    private void drawDarkness(Graphics2D g, int camX, int camY) {
        float px = (float) player.x - camX;
        float py = (float) player.y - camY;
        
        float radius = 280f + (float)(Math.sin(System.currentTimeMillis() * 0.015) * 6f);
        
        RadialGradientPaint paint = new RadialGradientPaint(
                px, py, Math.max(10, radius),
                new float[]{0f, 0.55f, 1f},
                new Color[]{new Color(0, 0, 0, 0), new Color(7, 9, 13, 130), new Color(7, 9, 13, 255)});
        g.setPaint(paint);
        g.fillRect(0, 0, VIEW_W, VIEW_H - HUD_H);
        g.setPaint(null);
    }

    private void drawPause(Graphics2D g) {
        g.setColor(new Color(7, 9, 13, 190));
        g.fillRect(0, 0, VIEW_W, VIEW_H);
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        
        g.setColor(new Color(20, 25, 30, 240));
        g.fillRect(260, 180, VIEW_W - 520, VIEW_H - 360);
        g.setColor(new Color(185, 140, 45));
        g.drawRect(262, 182, VIEW_W - 524, VIEW_H - 364);
        g.setColor(new Color(245, 215, 80, 100));
        g.drawRect(265, 185, VIEW_W - 530, VIEW_H - 370);
        
        g.setFont(new Font("Monospaced", Font.BOLD, 36));
        center(g, "Game Paused", 240, new Color(245, 215, 80));
        
        g.setFont(new Font("Monospaced", Font.PLAIN, 16));
        int py = 290;
        center(g, "ESC - Resume Exploration", py, Color.WHITE);
        center(g, "S   - Save Progress", py + 30, new Color(180, 225, 180));
        center(g, "L   - Load Save File", py + 60, new Color(180, 210, 225));
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    }

    private void drawTransition(Graphics2D g) {
        int alpha = Math.min(235, (int) (transition * 150));
        g.setColor(new Color(7, 9, 13, alpha));
        g.fillRect(0, 0, VIEW_W, VIEW_H);
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        
        g.setFont(new Font("Monospaced", Font.BOLD, 32));
        center(g, transitionText, 292, new Color(0, 0, 0, alpha));
        center(g, transitionText, 290, new Color(245, 215, 80, alpha));
        
        g.setColor(new Color(185, 140, 45, alpha));
        int lineW = 380;
        g.fillRect((VIEW_W - lineW) / 2, 315, lineW, 3);
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    }

    private void drawEnd(Graphics2D g, String title, String subtitle) {
        drawStoneBackdrop(g, false);
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        
        g.setColor(new Color(15, 20, 25, 220));
        g.fillRect(200, 100, VIEW_W - 400, VIEW_H - 200);
        g.setColor(new Color(185, 140, 45));
        g.drawRect(202, 102, VIEW_W - 404, VIEW_H - 204);
        g.setColor(new Color(245, 215, 80, 100));
        g.drawRect(205, 105, VIEW_W - 410, VIEW_H - 210);
        
        Color titleColor = title.equals("GAME OVER") ? new Color(240, 70, 80) : new Color(88, 235, 255);
        g.setFont(new Font("Monospaced", Font.BOLD, 40));
        center(g, title, 160, titleColor);
        
        g.setFont(new Font("Monospaced", Font.ITALIC, 16));
        center(g, subtitle, 205, Color.LIGHT_GRAY);
        
        g.setFont(new Font("Monospaced", Font.BOLD, 18));
        int sy = 250;
        g.setColor(new Color(237, 184, 80));
        g.drawString("Treasure Collected: " + treasure, 260, sy);
        g.drawString("Enemies Defeated:   " + defeatedEnemies, 260, sy + 30);
        g.drawString("Deepest Level:      " + level + " / " + MAX_LEVEL, 260, sy + 60);
        
        int minutes = (int) (totalTimeSpent / 60);
        int seconds = (int) (totalTimeSpent % 60);
        g.drawString(String.format("Expedition Time:    %02d:%02d", minutes, seconds), 260, sy + 90);
        
        int pulse = 170 + (int)(Math.sin(System.currentTimeMillis() * 0.006) * 85);
        g.setFont(new Font("Monospaced", Font.BOLD, 18));
        center(g, "ENTER: Return to Title Screen", VIEW_H - 140, new Color(110, 235, 178, pulse));
        
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    }

    private void drawStoneBackdrop(Graphics2D g, boolean scroll) {
        int offsetX = 0;
        int offsetY = 0;
        if (scroll) {
            double time = System.currentTimeMillis() * 0.015;
            offsetX = (int) (time % TILE);
            offsetY = (int) (time % TILE);
        }
        for (int y = -TILE; y < VIEW_H + TILE; y += TILE) {
            for (int x = -TILE; x < VIEW_W + TILE; x += TILE) {
                int px = x + offsetX;
                int py = y + offsetY;
                int lx = (px - offsetX) / TILE;
                int ly = (py - offsetY) / TILE;
                g.setColor((lx + ly) % 2 == 0 ? new Color(16, 20, 22) : new Color(22, 26, 28));
                g.fillRect(px, py, TILE, TILE);
                g.setColor(new Color(36, 42, 45));
                g.drawRect(px, py, TILE, TILE);
            }
        }
    }

    private void center(Graphics2D g, String text, int y, Color color) {
        FontMetrics fm = g.getFontMetrics();
        g.setColor(color);
        g.drawString(text, (VIEW_W - fm.stringWidth(text)) / 2, y);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    enum GameState {INTRO, PLAYING, PAUSED, GAME_OVER, WIN}

    enum Tab { STATS, INVENTORY, SPELLBOOK, QUESTS }

    enum Tile {
        WALL, FLOOR, DOOR, HIDDEN, TRAP, KEY, TREASURE, CHEST, SWITCH, CRYSTAL
    }

    enum Direction {
        UP(0, -1), DOWN(0, 1), LEFT(-1, 0), RIGHT(1, 0);
        final int dx;
        final int dy;

        Direction(int dx, int dy) {
            this.dx = dx;
            this.dy = dy;
        }
    }

    static final class Input extends KeyAdapter {
        private final boolean[] down = new boolean[512];
        private final boolean[] pressed = new boolean[512];

        @Override
        public void keyPressed(KeyEvent e) {
            int code = e.getKeyCode();
            if (code < down.length) {
                if (!down[code]) {
                    pressed[code] = true;
                }
                down[code] = true;
            }
        }

        @Override
        public void keyReleased(KeyEvent e) {
            int code = e.getKeyCode();
            if (code < down.length) {
                down[code] = false;
            }
        }

        boolean isDown(int code) {
            return code < down.length && down[code];
        }

        boolean consume(int code) {
            if (code >= pressed.length || !pressed[code]) {
                return false;
            }
            pressed[code] = false;
            return true;
        }
    }

    static final class Player {
        double x;
        double y;
        int health = 6;
        int maxHealth = 6;
        int keys = 0;
        double invulnerable = 0;
        double trapCooldown = 0;
        private double walkFrame = 0;
        Direction facing = Direction.DOWN;
        double swingTimer = 0;

        Player(double x, double y) {
            this.x = x;
            this.y = y;
        }

        void update(Input input, Dungeon dungeon, double dt) {
            double dx = 0;
            double dy = 0;
            if (input.isDown(KeyEvent.VK_A) || input.isDown(KeyEvent.VK_LEFT)) dx--;
            if (input.isDown(KeyEvent.VK_D) || input.isDown(KeyEvent.VK_RIGHT)) dx++;
            if (input.isDown(KeyEvent.VK_W) || input.isDown(KeyEvent.VK_UP)) dy--;
            if (input.isDown(KeyEvent.VK_S) || input.isDown(KeyEvent.VK_DOWN)) dy++;
            if (dx != 0 || dy != 0) {
                double length = Math.sqrt(dx * dx + dy * dy);
                dx /= length;
                dy /= length;
                walkFrame += dt * 8;
                
                if (dx < 0) facing = Direction.LEFT;
                else if (dx > 0) facing = Direction.RIGHT;
                else if (dy < 0) facing = Direction.UP;
                else if (dy > 0) facing = Direction.DOWN;
            }
            move(dungeon, dx * 145 * dt, 0);
            move(dungeon, 0, dy * 145 * dt);
            invulnerable = Math.max(0, invulnerable - dt);
            trapCooldown = Math.max(0, trapCooldown - dt);
            swingTimer = Math.max(0, swingTimer - dt);
        }

        void move(Dungeon dungeon, double dx, double dy) {
            double nx = x + dx;
            double ny = y + dy;
            Rectangle next = new Rectangle((int) nx - 10, (int) ny - 12, 20, 22);
            if (!dungeon.blocks(next)) {
                x = nx;
                y = ny;
            }
        }

        void hurt(int damage) {
            if (invulnerable > 0) {
                return;
            }
            health -= damage;
            invulnerable = 1.0;
        }

        int tileX() {
            return (int) (x / TILE);
        }

        int tileY() {
            return (int) (y / TILE);
        }

        Rectangle bounds() {
            return new Rectangle((int) x - 10, (int) y - 12, 20, 22);
        }

        void draw(Graphics2D g, int camX, int camY) {
            int sx = (int) x - camX;
            int sy = (int) y - camY;
            
            if (swingTimer > 0) {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                float progress = (float)(1.0 - swingTimer / 0.25);
                g.setColor(new Color(200, 245, 255, (int)((1.0 - progress) * 220)));
                g.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                
                int arcSize = 44;
                int ax = sx - arcSize / 2;
                int ay = sy - arcSize / 2;
                
                switch(facing) {
                    case UP -> g.drawArc(ax, ay - 18, arcSize, arcSize, 30, 120);
                    case DOWN -> g.drawArc(ax, ay + 12, arcSize, arcSize, 210, 120);
                    case LEFT -> g.drawArc(ax - 18, ay, arcSize, arcSize, 120, 120);
                    case RIGHT -> g.drawArc(ax + 18, ay, arcSize, arcSize, 300, 120);
                }
                g.setStroke(new BasicStroke(1f));
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            }

            if (invulnerable > 0 && ((int) (invulnerable * 12) % 2 == 0)) {
                return;
            }
            
            int bounce = Math.abs((int) (Math.sin(walkFrame) * 2));
            
            g.setColor(new Color(38, 29, 24));
            g.fillOval(sx - 8, sy + 9, 18, 6);
            
            g.setColor(new Color(110, 75, 40));
            g.fillOval(sx - 12, sy - 2 - bounce, 5, 10);
            g.setColor(new Color(180, 185, 190));
            g.drawOval(sx - 12, sy - 2 - bounce, 5, 10);
            
            g.setColor(new Color(72, 116, 91));
            g.fillRect(sx - 8, sy - 6 - bounce, 16, 19);
            
            g.setColor(new Color(232, 184, 132));
            g.fillOval(sx - 7, sy - 18 - bounce, 14, 14);
            
            g.setColor(new Color(222, 204, 132));
            g.fillRect(sx - 8, sy - 21 - bounce, 16, 5);
            
            int step = (int) Math.sin(walkFrame) * 2;
            g.setColor(new Color(47, 53, 61));
            g.fillRect(sx - 7, sy + 13, 5, 8 + step);
            g.fillRect(sx + 3, sy + 13, 5, 8 - step);
        }
    }

    static final class Enemy {
        double x;
        double y;
        int health;
        final boolean boss;
        double pathTimer = 0;
        List<Point> path = new ArrayList<>();

        Enemy(double x, double y, boolean boss) {
            this.x = x;
            this.y = y;
            this.boss = boss;
            this.health = boss ? 8 : 2;
        }

        void update(Dungeon dungeon, Player player, double dt) {
            pathTimer -= dt;
            if (pathTimer <= 0) {
                path = dungeon.findPathBacktracking(tileX(), tileY(), player.tileX(), player.tileY(), true);
                pathTimer = boss ? 0.25 : 0.45;
            }
            if (path.size() > 1) {
                Point next = path.get(1);
                double tx = (next.x + 0.5) * TILE;
                double ty = (next.y + 0.5) * TILE;
                double dx = tx - x;
                double dy = ty - y;
                double distance = Math.max(1, Math.sqrt(dx * dx + dy * dy));
                double speed = boss ? 82 : 72;
                x += dx / distance * speed * dt;
                y += dy / distance * speed * dt;
            }
        }

        void bumpAway(Player player) {
            double dx = x - player.x;
            double dy = y - player.y;
            double d = Math.max(1, Math.sqrt(dx * dx + dy * dy));
            x += dx / d * 12;
            y += dy / d * 12;
        }

        int tileX() {
            return clamp((int) (x / TILE), 0, MAP_W - 1);
        }

        int tileY() {
            return clamp((int) (y / TILE), 0, MAP_H - 1);
        }

        Rectangle bounds() {
            int size = boss ? 30 : 22;
            return new Rectangle((int) x - size / 2, (int) y - size / 2, size, size);
        }

        void draw(Graphics2D g, int camX, int camY) {
            int sx = (int) x - camX;
            int sy = (int) y - camY;
            
            double walk = System.currentTimeMillis() * 0.008;
            int bounce = Math.abs((int)(Math.sin(walk) * 3));
            
            g.setColor(new Color(25, 12, 20));
            g.fillOval(sx - 12, sy + 9, 24, 7);
            
            g.setColor(boss ? new Color(116, 32, 93) : new Color(108, 43, 48));
            int size = boss ? 30 : 22;
            g.fillRect(sx - size / 2, sy - size / 2 - bounce, size, size);
            
            g.setColor(new Color(255, 68, 72));
            int eyeY = sy - 4 - bounce;
            g.fillRect(sx - (boss ? 9 : 6), eyeY, 4, 4);
            g.fillRect(sx + (boss ? 5 : 2), eyeY, 4, 4);
            
            if (boss) {
                g.setColor(new Color(245, 190, 40));
                int[] cx = {sx - 15, sx - 10, sx - 5, sx, sx + 5, sx + 10, sx + 15};
                int[] cy = {sy - 15 - bounce, sy - 22 - bounce, sy - 17 - bounce, sy - 24 - bounce, sy - 17 - bounce, sy - 22 - bounce, sy - 15 - bounce};
                g.drawPolyline(cx, cy, 7);
                g.drawLine(sx - 15, sy - 15 - bounce, sx + 15, sy - 15 - bounce);
            }
        }
    }

    private void spawnParticle(double x, double y, double vx, double vy, Color color, double size, double maxAge) {
        particles.add(new Particle(x, y, vx, vy, color, size, maxAge, false));
    }

    private void spawnParticle(double x, double y, double vx, double vy, Color color, double size, double maxAge, boolean gravity) {
        particles.add(new Particle(x, y, vx, vy, color, size, maxAge, gravity));
    }

    private void spawnFloatingText(double x, double y, String text, Color color) {
        floatingTexts.add(new FloatingText(x, y, text, color));
    }

    private void spawnGoldSparkles(int tx, int ty) {
        double px = (tx + 0.5) * TILE;
        double py = (ty + 0.5) * TILE;
        for (int i = 0; i < 12; i++) {
            double vx = (random.nextDouble() - 0.5) * 60;
            double vy = (random.nextDouble() - 0.5) * 60 - 20;
            spawnParticle(px, py, vx, vy, new Color(240, 205, 72), 3 + random.nextInt(3), 0.4 + random.nextDouble() * 0.4, false);
        }
    }

    private void spawnWoodSplinters(int tx, int ty) {
        double px = (tx + 0.5) * TILE;
        double py = (ty + 0.5) * TILE;
        for (int i = 0; i < 15; i++) {
            double vx = (random.nextDouble() - 0.5) * 70;
            double vy = (random.nextDouble() - 0.5) * 70 - 10;
            spawnParticle(px, py, vx, vy, new Color(130, 90, 50), 2 + random.nextInt(4), 0.3 + random.nextDouble() * 0.3, true);
        }
    }

    private void spawnCrystalSparkles(int tx, int ty) {
        double px = (tx + 0.5) * TILE;
        double py = (ty + 0.5) * TILE;
        for (int i = 0; i < 35; i++) {
            double vx = (random.nextDouble() - 0.5) * 140;
            double vy = (random.nextDouble() - 0.5) * 140;
            spawnParticle(px, py, vx, vy, new Color(88, 235, 255), 3 + random.nextInt(4), 0.6 + random.nextDouble() * 0.6, false);
        }
    }

    static final class Particle {
        double x, y;
        double vx, vy;
        Color color;
        double size;
        double age;
        double maxAge;
        boolean gravity;

        Particle(double x, double y, double vx, double vy, Color color, double size, double maxAge, boolean gravity) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.color = color;
            this.size = size;
            this.age = 0;
            this.maxAge = maxAge;
            this.gravity = gravity;
        }

        void update(double dt) {
            x += vx * dt;
            y += vy * dt;
            if (gravity) {
                vy += 180 * dt;
            }
            age += dt;
        }

        void draw(Graphics2D g, int camX, int camY) {
            int sx = (int) x - camX;
            int sy = (int) y - camY;
            float alpha = (float) (1.0 - (age / maxAge));
            if (alpha < 0) alpha = 0;
            if (alpha > 1) alpha = 1;
            g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), (int) (alpha * 255)));
            g.fillRect(sx - (int)(size / 2), sy - (int)(size / 2), (int) size, (int) size);
        }
    }

    static final class FloatingText {
        double x, y;
        String text;
        Color color;
        double age;
        double maxAge;

        FloatingText(double x, double y, String text, Color color) {
            this.x = x;
            this.y = y;
            this.text = text;
            this.color = color;
            this.age = 0;
            this.maxAge = 0.8;
        }

        void update(double dt) {
            y -= 40 * dt;
            age += dt;
        }

        void draw(Graphics2D g, int camX, int camY) {
            int sx = (int) x - camX;
            int sy = (int) y - camY;
            float alpha = (float) (1.0 - (age / maxAge));
            if (alpha < 0) alpha = 0;
            if (alpha > 1) alpha = 1;
            g.setFont(new Font("Monospaced", Font.BOLD, 14));
            
            g.setColor(new Color(0, 0, 0, (int) (alpha * 200)));
            g.drawString(text, sx - g.getFontMetrics().stringWidth(text) / 2 + 1, sy + 1);
            
            g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), (int) (alpha * 255)));
            g.drawString(text, sx - g.getFontMetrics().stringWidth(text) / 2, sy);
        }
    }

    static final class Dungeon {
        final int width;
        final int height;
        final Tile[][] tiles;
        final boolean[][] seen;
        final boolean[][] visible;
        final Point start;
        final Point exit;
        final Point bossSpawn;
        final List<Point> enemySpawns = new ArrayList<>();
        final Puzzle puzzle = new Puzzle();
        final Random random;
        Point hiddenDoor;

        Dungeon(int width, int height, long seed) {
            this.width = width;
            this.height = height;
            this.random = new Random(seed);
            this.tiles = new Tile[height][width];
            this.seen = new boolean[height][width];
            this.visible = new boolean[height][width];
            this.start = new Point(1, 1);
            this.exit = new Point(width - 2, height - 2);
            this.bossSpawn = new Point(width - 4, height - 4);
        }

        static Dungeon generate(int width, int height, int level, long seed) {
            Dungeon d = new Dungeon(width, height, seed);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    d.tiles[y][x] = Tile.WALL;
                }
            }
            d.carveMaze(d.start.x, d.start.y);
            d.addRooms(level);
            d.placeFeatures(level);
            d.set(d.start.x, d.start.y, Tile.FLOOR);
            d.set(d.exit.x, d.exit.y, Tile.CRYSTAL);
            return d;
        }

        void carveMaze(int x, int y) {
            set(x, y, Tile.FLOOR);
            List<Direction> directions = new ArrayList<>(List.of(Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT));
            Collections.shuffle(directions, random);
            for (Direction dir : directions) {
                int nx = x + dir.dx * 2;
                int ny = y + dir.dy * 2;
                if (inBounds(nx, ny) && tile(nx, ny) == Tile.WALL) {
                    set(x + dir.dx, y + dir.dy, Tile.FLOOR);
                    carveMaze(nx, ny);
                }
            }
        }

        void addRooms(int level) {
            for (int i = 0; i < 7 + level; i++) {
                int rw = 3 + random.nextInt(5);
                int rh = 3 + random.nextInt(4);
                int rx = 1 + random.nextInt(width - rw - 2);
                int ry = 1 + random.nextInt(height - rh - 2);
                for (int y = ry; y < ry + rh; y++) {
                    for (int x = rx; x < rx + rw; x++) {
                        set(x, y, Tile.FLOOR);
                    }
                }
            }
        }

        void placeFeatures(int level) {
            List<Point> floors = floors();
            Collections.shuffle(floors, random);
            placeMany(floors, Tile.TRAP, 8 + level * 3);
            placeMany(floors, Tile.TREASURE, 5 + level);
            placeMany(floors, Tile.KEY, 3 + level);
            placeMany(floors, Tile.CHEST, 2);
            for (Point p : floors) {
                if (Point.distance(p.x, p.y, start.x, start.y) > 8 && enemySpawns.size() < 12) {
                    enemySpawns.add(p);
                }
            }
            for (Point p : floors) {
                if (Point.distance(p.x, p.y, start.x, start.y) > 12 && tile(p.x, p.y) == Tile.FLOOR) {
                    set(p.x, p.y, Tile.DOOR);
                    break;
                }
            }
            List<Point> switches = new ArrayList<>();
            for (Point p : floors) {
                if (switches.size() == 3) {
                    break;
                }
                if (tile(p.x, p.y) == Tile.FLOOR && Point.distance(p.x, p.y, start.x, start.y) > 5) {
                    set(p.x, p.y, Tile.SWITCH);
                    switches.add(p);
                }
            }
            puzzle.configure(switches, random);
            for (Point p : floors) {
                if (tile(p.x, p.y) == Tile.FLOOR && Point.distance(p.x, p.y, exit.x, exit.y) < 8) {
                    set(p.x, p.y, Tile.HIDDEN);
                    hiddenDoor = p;
                    break;
                }
            }
        }

        void placeMany(List<Point> floors, Tile tile, int count) {
            int placed = 0;
            for (Point p : floors) {
                if (placed >= count) {
                    return;
                }
                if (this.tile(p.x, p.y) == Tile.FLOOR && Point.distance(p.x, p.y, start.x, start.y) > 4) {
                    set(p.x, p.y, tile);
                    placed++;
                }
            }
        }

        List<Point> floors() {
            List<Point> out = new ArrayList<>();
            for (int y = 1; y < height - 1; y++) {
                for (int x = 1; x < width - 1; x++) {
                    if (tile(x, y) == Tile.FLOOR) {
                        out.add(new Point(x, y));
                    }
                }
            }
            return out;
        }

        List<Point> findPathBacktracking(int sx, int sy, int ex, int ey, boolean avoidTraps) {
            boolean[][] visited = new boolean[height][width];
            List<Point> path = new ArrayList<>();
            if (dfs(sx, sy, ex, ey, avoidTraps, visited, path)) {
                return path;
            }
            return List.of(new Point(sx, sy));
        }

        boolean dfs(int x, int y, int ex, int ey, boolean avoidTraps, boolean[][] visited, List<Point> path) {
            if (!inBounds(x, y) || visited[y][x] || blockedForPath(x, y, avoidTraps)) {
                return false;
            }
            visited[y][x] = true;
            path.add(new Point(x, y));
            if (x == ex && y == ey) {
                return true;
            }
            List<Direction> dirs = new ArrayList<>(List.of(Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT));
            dirs.sort(Comparator.comparingInt(d -> Math.abs(ex - (x + d.dx)) + Math.abs(ey - (y + d.dy))));
            for (Direction dir : dirs) {
                if (dfs(x + dir.dx, y + dir.dy, ex, ey, avoidTraps, visited, path)) {
                    return true;
                }
            }
            path.remove(path.size() - 1);
            return false;
        }

        boolean blocks(Rectangle r) {
            int minX = Math.max(0, r.x / TILE);
            int minY = Math.max(0, r.y / TILE);
            int maxX = Math.min(width - 1, (r.x + r.width) / TILE);
            int maxY = Math.min(height - 1, (r.y + r.height) / TILE);
            for (int y = minY; y <= maxY; y++) {
                for (int x = minX; x <= maxX; x++) {
                    Tile tile = tile(x, y);
                    if (tile == Tile.WALL || tile == Tile.DOOR || tile == Tile.HIDDEN) {
                        return true;
                    }
                }
            }
            return false;
        }

        boolean blockedForPath(int x, int y, boolean avoidTraps) {
            Tile t = tile(x, y);
            return t == Tile.WALL || t == Tile.DOOR || t == Tile.HIDDEN || (avoidTraps && t == Tile.TRAP);
        }

        Tile tile(int x, int y) {
            if (!inBounds(x, y)) {
                return Tile.WALL;
            }
            return tiles[y][x];
        }

        void set(int x, int y, Tile tile) {
            if (inBounds(x, y)) {
                tiles[y][x] = tile;
            }
        }

        boolean inBounds(int x, int y) {
            return x > 0 && y > 0 && x < width - 1 && y < height - 1;
        }

        void openHiddenRoom() {
            if (hiddenDoor != null) {
                set(hiddenDoor.x, hiddenDoor.y, Tile.FLOOR);
            }
        }

        void clearVisibility() {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    visible[y][x] = false;
                }
            }
        }
    }

    static final class Puzzle {
        private final List<Point> sequence = new ArrayList<>();
        private int index = 0;

        void configure(List<Point> switches, Random random) {
            sequence.clear();
            sequence.addAll(switches);
            Collections.shuffle(sequence, random);
            index = 0;
        }

        boolean press(int x, int y) {
            if (sequence.isEmpty()) {
                return false;
            }
            Point expected = sequence.get(index);
            if (expected.x == x && expected.y == y) {
                index++;
                return index >= sequence.size();
            }
            index = 0;
            return false;
        }

        String progressText() {
            return index + "/" + sequence.size();
        }
    }

    static final class Sound {
        void pickup() {
            tone(760, 70);
        }

        void hit() {
            tone(130, 90);
        }

        void door() {
            tone(260, 120);
        }

        void chime() {
            tone(640, 80);
            tone(880, 80);
        }

        void victory() {
            tone(520, 100);
            tone(680, 100);
            tone(920, 150);
        }

        void tone(int hz, int ms) {
            new Thread(() -> {
                try {
                    AudioFormat format = new AudioFormat(44100, 8, 1, true, false);
                    SourceDataLine line = AudioSystem.getSourceDataLine(format);
                    line.open(format);
                    line.start();
                    byte[] data = new byte[(int) (44100 * ms / 1000.0)];
                    for (int i = 0; i < data.length; i++) {
                        data[i] = (byte) (Math.sin(i / (44100.0 / hz) * 2 * Math.PI) * 42);
                    }
                    line.write(data, 0, data.length);
                    line.drain();
                    line.close();
                } catch (Exception ignored) {
                }
            }, "temple-sound").start();
        }
    }

    static final class Point {
        final int x;
        final int y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }

        static double distance(int ax, int ay, int bx, int by) {
            int dx = ax - bx;
            int dy = ay - by;
            return Math.sqrt(dx * dx + dy * dy);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Point p)) {
                return false;
            }
            return x == p.x && y == p.y;
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y);
        }
    }
}
