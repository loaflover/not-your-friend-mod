package io.github.loaflover.notyourfriend;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Plain properties file. Missing or invalid values fall back to the default and the file is rewritten. */
public final class Config {
    public boolean enabled = true;
    public int minMinutesBetween = 20;
    public int maxMinutesBetween = 60;
    public double aloneRadius = 40;
    public double friendDistance = 60;
    public double damage = 4;
    public boolean canKill = true;
    public double health = 20;
    public boolean voices = true;
    public boolean tellPlayers = true;
    public boolean chat = true;
    public boolean solo = true;
    public double attackChance = 0.7;
    public int shortestVisit = 90;
    public int longestVisit = 240;

    private final List<String> lines = new ArrayList<>();
    private final Properties in = new Properties();

    public static Config load(Path file) {
        Config c = new Config();
        if (Files.exists(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                c.in.load(r);
            } catch (IOException | IllegalArgumentException e) {
                NotYourFriend.LOG.warn("Could not read {}, using defaults", file, e);
                c.in.clear();
            }
        }
        c.lines.add("# Not Your Friend. Restart the server after changing this file.");
        c.lines.add("");
        c.enabled = c.flag("enabled", c.enabled, "Let fakes appear by themselves. The command works either way");
        c.minMinutesBetween = (int) c.num("minMinutesBetween", c.minMinutesBetween, 1, 10000, "Shortest wait between two fakes for the same player");
        c.maxMinutesBetween = (int) c.num("maxMinutesBetween", c.maxMinutesBetween, 1, 10000, "Longest wait. After it, the fake still waits until the player is alone");
        c.maxMinutesBetween = Math.max(c.minMinutesBetween, c.maxMinutesBetween);
        c.aloneRadius = c.num("aloneRadius", c.aloneRadius, 8, 256, "A player is alone when nobody else is within this many blocks");
        c.friendDistance = c.num("friendDistance", c.friendDistance, 8, 100000, "The real friend must be at least this far away");
        c.solo = c.flag("solo", c.solo, "With only one player online, in single player for example, it looks and acts like that player");
        c.shortestVisit = (int) c.num("shortestVisit", c.shortestVisit, 5, 3600, "Seconds it behaves more or less like a friend, at least");
        c.longestVisit = Math.max(c.shortestVisit, (int) c.num("longestVisit", c.longestVisit, 5, 3600, "And at most"));
        c.attackChance = c.num("attackChance", c.attackChance, 0, 1, "How often it ends in an attack. Otherwise it walks off and is gone. It always fights back when hit enough");
        c.damage = c.num("damage", c.damage, 0, 100, "Damage per hit. Armour and difficulty count, and peaceful means none. 0 = it never attacks");
        c.canKill = c.flag("canKill", c.canKill, "If false, it stops at one heart and disappears");
        c.health = c.num("health", c.health, 1, 1000, "How much damage it takes before it dies");
        c.chat = c.flag("chat", c.chat, "It writes things in chat that the friend wrote before. Only the haunted player sees them, and the server log marks them");
        c.voices = c.flag("voices", c.voices, "With Simple Voice Chat installed: replay things players said. Only players who typed /notyourfriend voice true are ever recorded");
        c.tellPlayers = c.flag("tellPlayers", c.tellPlayers, "Tell players when they join that their movement and chat are copied, and how to refuse");
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.write(file, c.lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            NotYourFriend.LOG.warn("Could not write {}", file, e);
        }
        return c;
    }

    private double num(String key, double def, double min, double max, String help) {
        double v = def;
        String s = in.getProperty(key);
        if (s != null) {
            try {
                v = Double.parseDouble(s.trim());
                if (Double.isNaN(v)) v = def;
            } catch (NumberFormatException e) {
                NotYourFriend.LOG.warn("Config: {} is not a number, using {}", key, def);
            }
        }
        v = Math.min(max, Math.max(min, v));
        put(key, v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v), help);
        return v;
    }

    private boolean flag(String key, boolean def, String help) {
        String s = in.getProperty(key);
        boolean v = s == null ? def : def ? !s.trim().equalsIgnoreCase("false") : s.trim().equalsIgnoreCase("true");
        put(key, Boolean.toString(v), help);
        return v;
    }

    private void put(String key, String value, String help) {
        lines.add("# " + help);
        lines.add(key + "=" + value);
    }
}
