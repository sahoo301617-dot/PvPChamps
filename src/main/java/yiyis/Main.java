package yiyis;

import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import java.util.*;
import java.util.function.Consumer;

public class Main extends JavaPlugin implements Listener {
    static final int FIGHT = 5, R = 40, Y = 100, ARENAS = 10;
    static final String[] KITS = {"Crystal", "Cart HT", "Sword", "UHC", "Diamond Pot", "Diamond SMP", "SpearMace"};
    static final Material[] ICONS = {Material.END_CRYSTAL, Material.TNT_MINECART, Material.DIAMOND_SWORD,
            Material.LAVA_BUCKET, Material.SPLASH_POTION, Material.SHIELD, Material.MACE};

    World world;
    final List<Equipo> equipos = new ArrayList<>();
    final List<Equipo> cola = new ArrayList<>();
    final Match[] arenas = new Match[ARENAS];
    final boolean[] ready = new boolean[ARENAS];
    final Map<UUID, UUID> watching = new HashMap<>();
    final Random rnd = new Random();

    static class Equipo {
        UUID leader;
        final Set<UUID> members = new LinkedHashSet<>();
    }

    static class Menu implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Consumer<Player>> actions = new HashMap<>();
        boolean vote;
        public Inventory getInventory() { return inv; }
    }

    class Match {
        int arena, phase, time;
        boolean test, over;
        final List<List<UUID>> teams = new ArrayList<>();
        final UUID[] leader = new UUID[2], fighter = new UUID[2];
        final Map<UUID, Integer> votes = new HashMap<>();
        final Set<Integer> banned = new HashSet<>();
        Entity dummy;
        int kit, tie = -1;
        boolean between;
        final int[] score = new int[2];
        final Set<Integer> used = new HashSet<>();

        List<Player> players() {
            List<Player> l = new ArrayList<>();
            for (List<UUID> t : teams) for (UUID u : t) if (Bukkit.getPlayer(u) != null) l.add(Bukkit.getPlayer(u));
            return l;
        }
        int side(UUID u) { return teams.get(0).contains(u) ? 0 : 1; }
        boolean fighting(UUID u) { return !over && !between && phase == FIGHT && (u.equals(fighter[0]) || u.equals(fighter[1])); }
        void say(String s) { players().forEach(p -> p.sendMessage("§6[YiyisChamps] §f" + s)); }
    }

    @Override
    public void onEnable() {
        world = Bukkit.createWorld(new WorldCreator("yiyischamps").generator(new ChunkGenerator() {}));
        world.setTime(6000);
        world.setSpawnLocation(0, Y + 1, 0);
        buildLobby();
        for (int i = 0; i < ARENAS; i++) rebuild(i);
        getServer().getPluginManager().registerEvents(this, this);
        new BukkitRunnable() { public void run() { tick(); } }.runTaskTimer(this, 20, 20);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) if (p.getWorld().equals(world)) { p.closeInventory(); toLobby(p); }
    }

    // ---------- MAPAS ----------
    void set(int x, int y, int z, Material m) {
        Block b = world.getBlockAt(x, y, z);
        if (b.getType() != m) b.setType(m, false);
    }

    void buildLobby() {
        for (int x = -30; x <= 30; x++) for (int z = -30; z <= 30; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d > 30) continue;
            Material m = d > 28 ? Material.DARK_PRISMARINE : (int) d % 8 == 0 ? Material.SEA_LANTERN
                    : (x == 0 || z == 0) ? Material.RED_CONCRETE : Material.SMOOTH_QUARTZ;
            set(x, Y, z, m);
            set(x, Y - 1, z, Material.STONE_BRICKS);
            if (d > 29) for (int y = 1; y <= 2; y++) set(x, Y + y, z, Material.PRISMARINE_WALL);
            if (d > 29) for (int y = 3; y <= 8; y++) set(x, Y + y, z, Material.BARRIER);
        }
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) for (int s = -5; s <= 5; s++) { // 4 arcos
            int x = d[0] * 22 + d[1] * s, z = d[1] * 22 + d[0] * s;
            if (Math.abs(s) >= 4) for (int y = 1; y <= 7; y++) set(x, Y + y, z, Material.QUARTZ_PILLAR);
            set(x, Y + 8, z, Material.DARK_PRISMARINE);
            if (s == 0) set(x, Y + 7, z, Material.SEA_LANTERN);
        }
        for (int x : new int[]{-14, 14}) for (int z : new int[]{-14, 14}) { // arboles de cerezo
            for (int y = 1; y <= 4; y++) set(x, Y + y, z, Material.CHERRY_LOG);
            for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) for (int c = 4; c <= 7; c++)
                if (a * a + b * b + (c - 5) * (c - 5) * 2 <= 10 && !(a == 0 && b == 0 && c == 4)) {
                    Block bl = world.getBlockAt(x + a, Y + c, z + b);
                    if (bl.getType().isAir()) bl.setBlockData(Bukkit.createBlockData("minecraft:cherry_leaves[persistent=true]"), false);
                }
        }
    }

    Location center(int i) { return new Location(world, i * 300 + 0.5, Y + 1, 1000.5); }

    void rebuild(int i) {
        ready[i] = false;
        int cx = i * 300, cz = 1000;
        new BukkitRunnable() {
            int x = -R - 1;
            public void run() {
                for (int z = -R - 1; z <= R + 1; z++) {
                    boolean wall = Math.abs(x) == R + 1 || Math.abs(z) == R + 1;
                    boolean tower = Math.abs(x) > R - 4 && Math.abs(z) > R - 4;
                    for (int y = Y - 4; y <= Y + 40; y++) {
                        Material m = Material.AIR;
                        int h = y - Y;
                        if (h == -4) m = Material.BEDROCK;
                        else if (wall) {
                            int top = tower ? 18 : ((x + z) % 2 == 0 ? 12 : 11);
                            m = h > top ? Material.BARRIER : (h == 7 && (x + z) % 6 == 0) ? Material.SEA_LANTERN
                                    : (h > 0 && h % 5 == 0) ? Material.MOSSY_STONE_BRICKS : Material.STONE_BRICKS;
                        } else if (h < 0) m = Material.DIRT;
                        else if (h == 0) m = (x == 0 || z == 0) ? Material.DIRT_PATH : Material.GRASS_BLOCK;
                        set(cx + x, y, cz + z, m);
                    }
                }
                if (++x > R + 1) {
                    for (Entity e : world.getNearbyEntities(center(i), R + 2, 45, R + 2))
                        if (!(e instanceof Player)) e.remove();
                    ready[i] = true;
                    cancel();
                }
            }
        }.runTaskTimer(this, 1, 1);
    }

    boolean insideArena(Location l) {
        if (!l.getWorld().equals(world)) return false;
        int i = Math.round((l.getBlockX()) / 300f);
        return i >= 0 && i < ARENAS && Math.abs(l.getBlockX() - i * 300) <= R
                && Math.abs(l.getBlockZ() - 1000) <= R && l.getBlockY() > Y - 4 && l.getBlockY() <= Y + 35;
    }

    // ---------- ITEMS Y KITS ----------
    ItemStack item(Material m, int n, String name) {
        ItemStack it = new ItemStack(m, n);
        ItemMeta meta = it.getItemMeta();
        meta.setDisplayName(name);
        it.setItemMeta(meta);
        return it;
    }

    ItemStack it(String m, int n, String... ench) {
        ItemStack it = new ItemStack(Objects.requireNonNull(Material.matchMaterial(m), m), n);
        for (String e : ench) {
            String[] s = e.split(":");
            Enchantment en = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(s[0]));
            if (en != null) it.addUnsafeEnchantment(en, Integer.parseInt(s[1]));
        }
        return it;
    }

    ItemStack pot(PotionType t) {
        ItemStack it = new ItemStack(Material.SPLASH_POTION);
        PotionMeta m = (PotionMeta) it.getItemMeta();
        m.setBasePotionType(t);
        it.setItemMeta(m);
        return it;
    }

    ItemStack shulker(ItemStack... contents) {
        ItemStack it = new ItemStack(Material.SHULKER_BOX);
        BlockStateMeta m = (BlockStateMeta) it.getItemMeta();
        ShulkerBox box = (ShulkerBox) m.getBlockState();
        for (int i = 0; i < contents.length; i++) box.getInventory().setItem(i, contents[i]);
        m.setBlockState(box);
        it.setItemMeta(m);
        return it;
    }

    void add(Player p, int times, ItemStack s) {
        for (int i = 0; i < times; i++) p.getInventory().addItem(s.clone());
    }

    void armor(Player p, String mat, int head, int chest, int legs, int feet, boolean mend) {
        String[] parts = {"helmet", "chestplate", "leggings", "boots"};
        int[] lv = {head, chest, legs, feet};
        ItemStack[] a = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            a[i] = it(mat + "_" + parts[i], 1, "protection:" + lv[i], "unbreaking:3");
            if (mend) a[i].addUnsafeEnchantment(Enchantment.MENDING, 1);
        }
        p.getInventory().setHelmet(a[0]);
        p.getInventory().setChestplate(a[1]);
        p.getInventory().setLeggings(a[2]);
        p.getInventory().setBoots(a[3]);
    }

    void enchantArmor(ItemStack s, String key, int lv) {
        s.addUnsafeEnchantment(Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key)), lv);
    }

    void giveKit(Player p, int k) {
        PlayerInventory in = p.getInventory();
        in.clear();
        String[] m3 = {"unbreaking:3", "mending:1"};
        switch (k) {
            case 0 -> { // Crystal
                armor(p, "netherite", 4, 4, 4, 4, true);
                in.getLeggings().removeEnchantment(Enchantment.PROTECTION);
                enchantArmor(in.getLeggings(), "blast_protection", 4);
                enchantArmor(in.getLeggings(), "swift_sneak", 3);
                enchantArmor(in.getBoots(), "feather_falling", 4);
                add(p, 1, it("netherite_sword", 1, "sharpness:5", "unbreaking:3", "knockback:1"));
                add(p, 1, it("netherite_axe", 1, "sharpness:5", "efficiency:5", "unbreaking:3", "mending:1"));
                add(p, 1, it("netherite_pickaxe", 1, "efficiency:5", "unbreaking:3", "mending:1"));
                add(p, 1, it("crossbow", 1, "multishot:1", "quick_charge:3", "unbreaking:3"));
                for (String s : new String[]{"glowstone", "obsidian", "end_crystal", "respawn_anchor", "golden_apple"}) add(p, 1, it(s, 64));
                add(p, 7, it("ender_pearl", 16));
                add(p, 2, it("experience_bottle", 64));
                ItemStack ar = it("tipped_arrow", 64);
                PotionMeta pm = (PotionMeta) ar.getItemMeta();
                // Las flechas aplican 1/8 de la duracion: 4800 ticks = 30 s
                pm.addCustomEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 4800, 0), true);
                ar.setItemMeta(pm);
                add(p, 1, ar);
                add(p, 13, it("totem_of_undying", 1));
                in.setItemInOffHand(it("totem_of_undying", 1));
                add(p, 1, it("shield", 1, m3));
            }
            case 1 -> { // Cart HT
                armor(p, "netherite", 4, 4, 4, 4, true);
                add(p, 1, it("netherite_sword", 1, "sharpness:5", "knockback:1", "unbreaking:3", "mending:1"));
                add(p, 1, it("crossbow", 1, "piercing:4", "quick_charge:3", "unbreaking:3", "mending:1"));
                add(p, 1, it("flint_and_steel", 1, m3));
                for (String s : new String[]{"experience_bottle", "oak_log", "arrow", "golden_apple", "cobweb", "rail"}) add(p, 1, it(s, 64));
                add(p, 3, it("ender_pearl", 16));
                ItemStack[] box = new ItemStack[27];
                for (int i = 0; i < 27; i++) box[i] = i < 4 ? pot(PotionType.STRONG_STRENGTH) : i < 8 ? pot(PotionType.STRONG_SWIFTNESS) : it("tnt_minecart", 1);
                add(p, 2, shulker(box));
                in.setItemInOffHand(it("totem_of_undying", 1));
                for (int i = 0; in.firstEmpty() != -1; i++) add(p, 1, pot(i % 2 == 0 ? PotionType.STRONG_STRENGTH : PotionType.STRONG_SWIFTNESS));
            }
            case 2 -> { // Sword
                armor(p, "diamond", 3, 3, 3, 3, false);
                add(p, 1, it("diamond_sword", 1, "unbreaking:3"));
            }
            case 3 -> { // UHC
                armor(p, "diamond", 3, 2, 2, 3, false);
                add(p, 1, it("diamond_sword", 1, "sharpness:3"));
                add(p, 1, it("diamond_axe", 1, "efficiency:3"));
                add(p, 1, it("bow", 1));
                add(p, 1, it("crossbow", 1));
                add(p, 1, it("diamond_pickaxe", 1, "efficiency:2", "unbreaking:1"));
                add(p, 1, it("golden_apple", 10));
                add(p, 1, it("cobweb", 8));
                add(p, 2, it("lava_bucket", 1));
                add(p, 4, it("water_bucket", 1));
                add(p, 1, it("stone", 64));
                add(p, 1, it("oak_planks", 64));
                add(p, 1, it("arrow", 10));
                in.setItemInOffHand(it("shield", 1));
            }
            case 4 -> { // Diamond Pot
                armor(p, "diamond", 4, 4, 4, 4, false);
                add(p, 1, it("diamond_sword", 1, "sharpness:5", "unbreaking:3"));
                add(p, 3, pot(PotionType.STRONG_STRENGTH));
                add(p, 3, pot(PotionType.STRONG_SWIFTNESS));
                add(p, 3, pot(PotionType.STRONG_REGENERATION));
                add(p, 1, it("cooked_porkchop", 5));
                while (in.firstEmpty() != -1) add(p, 1, pot(PotionType.STRONG_HEALING));
                in.setItemInOffHand(pot(PotionType.STRONG_HEALING));
            }
            case 5 -> { // Diamond SMP
                armor(p, "diamond", 4, 4, 4, 4, true);
                enchantArmor(in.getHelmet(), "aqua_affinity", 1);
                enchantArmor(in.getHelmet(), "respiration", 3);
                enchantArmor(in.getBoots(), "feather_falling", 4);
                enchantArmor(in.getBoots(), "depth_strider", 3);
                enchantArmor(in.getLeggings(), "swift_sneak", 3);
                add(p, 1, it("netherite_sword", 1, "sharpness:5", "unbreaking:3", "mending:1", "fire_aspect:2"));
                add(p, 1, it("netherite_axe", 1, "sharpness:5", "unbreaking:3", "mending:1", "efficiency:5"));
                add(p, 1, it("cobweb", 64));
                add(p, 2, it("golden_apple", 64));
                add(p, 4, it("water_bucket", 1));
                add(p, 1, it("oak_log", 64));
                add(p, 4, pot(PotionType.STRONG_HEALING));
                add(p, 4, pot(PotionType.WEAVING));
                add(p, 2, pot(PotionType.SWIFTNESS));
                add(p, 2, pot(PotionType.FIRE_RESISTANCE));
                in.setItemInOffHand(it("shield", 1, m3));
            }
            default -> { // SpearMace
                armor(p, "netherite", 4, 4, 4, 4, false);
                enchantArmor(in.getBoots(), "feather_falling", 4);
                add(p, 1, it("netherite_sword", 1, "sharpness:5", "unbreaking:3"));
                add(p, 1, it("netherite_axe", 1, "sharpness:5", "unbreaking:3"));
                add(p, 1, it("netherite_spear", 1, "lunge:3", "sharpness:5", "unbreaking:3"));
                add(p, 1, it("mace", 1, "wind_burst:1", "density:5", "unbreaking:3"));
                add(p, 1, it("shield", 1, "unbreaking:3"));
                add(p, 4, it("wind_charge", 64));
                add(p, 3, it("ender_pearl", 16));
                add(p, 1, it("cooked_porkchop", 64));
                add(p, 1, it("totem_of_undying", 1));
                in.setItemInOffHand(it("totem_of_undying", 1));
                ItemStack[] box = new ItemStack[27];
                for (int i = 0; i < 27; i++) box[i] = pot(i % 2 == 0 ? PotionType.STRONG_STRENGTH : PotionType.STRONG_SWIFTNESS);
                add(p, 1, shulker(box));
                for (int i = 0; in.firstEmpty() != -1; i++) add(p, 1, pot(i % 2 == 0 ? PotionType.STRONG_STRENGTH : PotionType.STRONG_SWIFTNESS));
            }
        }
    }

    // ---------- JUGADORES ----------
    void clean(Player p) {
        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.setHealth(p.getMaxHealth());
        p.setFoodLevel(20);
        p.setSaturation(20);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setLevel(0);
        p.setExp(0);
        p.setItemOnCursor(null);
    }

    void toLobby(Player p) {
        watching.remove(p.getUniqueId());
        clean(p);
        p.setGameMode(GameMode.ADVENTURE);
        p.teleport(new Location(world, 0.5, Y + 1, 0.5));
        p.getInventory().setItem(4, item(Material.NETHER_STAR, 1, "§b§lBuscar partida §7(click derecho)"));
    }

    String name(UUID u) { return Bukkit.getOfflinePlayer(u).getName(); }
    Equipo of(UUID u) { return equipos.stream().filter(e -> e.members.contains(u)).findFirst().orElse(null); }
    Match match(UUID u) {
        for (Match m : arenas) if (m != null && (m.teams.get(0).contains(u) || m.teams.get(1).contains(u))) return m;
        return null;
    }

    // ---------- MENUS ----------
    Menu menu(String title, int size) {
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, size, title);
        return m;
    }

    void button(Menu m, int slot, ItemStack s, Consumer<Player> a) {
        m.inv.setItem(slot, s);
        m.actions.put(slot, a);
    }

    ItemStack head(UUID u) {
        ItemStack s = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta m = (SkullMeta) s.getItemMeta();
        m.setOwningPlayer(Bukkit.getOfflinePlayer(u));
        m.setDisplayName("§e" + name(u));
        s.setItemMeta(m);
        return s;
    }

    void teamMenu(Player p) {
        Equipo e = of(p.getUniqueId());
        Menu m = menu("§8Equipos", 27);
        if (e == null) {
            button(m, 13, item(Material.LIME_BANNER, 1, "§aCrear team"), x -> {
                if (of(x.getUniqueId()) != null) return;
                Equipo n = new Equipo();
                n.leader = x.getUniqueId();
                n.members.add(n.leader);
                equipos.add(n);
                teamMenu(x);
            });
        } else if (e.leader.equals(p.getUniqueId())) {
            button(m, 11, item(Material.RED_DYE, 1, "§cExpulsar jugador"), x -> playersMenu(x, false));
            button(m, 13, item(Material.EMERALD, 1, "§aInvitar jugador"), x -> playersMenu(x, true));
            button(m, 15, item(Material.TNT, 1, "§4Deshacer team"), x -> { disband(of(x.getUniqueId())); x.closeInventory(); });
        } else {
            int slot = 0;
            for (UUID u : e.members) m.inv.setItem(slot++, head(u));
            button(m, 22, item(Material.BARRIER, 1, "§cSalir del team"), x -> {
                Equipo t = of(x.getUniqueId());
                if (t != null) { t.members.remove(x.getUniqueId()); cola.remove(t); }
                x.closeInventory();
            });
        }
        p.openInventory(m.inv);
    }

    void playersMenu(Player p, boolean invite) {
        Equipo e = of(p.getUniqueId());
        if (e == null) return;
        Menu m = menu(invite ? "§8Invitar" : "§8Expulsar", 54);
        int slot = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            UUID u = o.getUniqueId();
            if (slot >= 45 || u.equals(p.getUniqueId()) || (invite ? of(u) != null : !e.members.contains(u))) continue;
            button(m, slot++, head(u), x -> {
                if (of(x.getUniqueId()) != e) return;
                x.closeInventory();
                if (!invite) { e.members.remove(u); cola.remove(e); x.sendMessage("§cExpulsado: " + name(u)); return; }
                Player t = Bukkit.getPlayer(u);
                if (t == null || of(u) != null || match(u) != null || e.members.size() >= 4) { x.sendMessage("§cNo se puede invitar."); return; }
                Menu inv = menu("§8Invitacion de " + x.getName(), 27);
                button(inv, 11, item(Material.LIME_WOOL, 1, "§aAceptar"), y -> {
                    y.closeInventory();
                    if (equipos.contains(e) && of(y.getUniqueId()) == null && e.members.size() < 4) {
                        e.members.add(y.getUniqueId());
                        e.members.forEach(id -> { if (Bukkit.getPlayer(id) != null) Bukkit.getPlayer(id).sendMessage("§a" + y.getName() + " entro al team (" + e.members.size() + "/4)"); });
                    }
                });
                button(inv, 15, item(Material.RED_WOOL, 1, "§cRechazar"), Player::closeInventory);
                t.openInventory(inv.inv);
            });
        }
        button(m, 49, item(Material.ARROW, 1, "§7Volver"), this::teamMenu);
        p.openInventory(m.inv);
    }

    void disband(Equipo e) {
        if (e == null) return;
        cola.remove(e);
        equipos.remove(e);
    }

    void queue(Player p) {
        Equipo e = of(p.getUniqueId());
        if (match(p.getUniqueId()) != null) return;
        if (e == null) { p.sendMessage("§cNecesitas un team: usa /teams"); return; }
        if (e.members.size() < 4) { p.sendMessage("§cTu team necesita 4 jugadores (" + e.members.size() + "/4)"); return; }
        boolean out = cola.remove(e);
        if (!out) cola.add(e);
        for (UUID u : e.members) if (Bukkit.getPlayer(u) != null)
            Bukkit.getPlayer(u).sendMessage(out ? "§cSaliste de la cola." : "§eEsperando partida...");
    }

    // ---------- PARTIDA ----------
    int freeArena() {
        for (int i = 0; i < ARENAS; i++) if (arenas[i] == null && ready[i]) return i;
        return -1;
    }

    void start(int a, Collection<UUID> t1, Collection<UUID> t2, boolean test) {
        Match m = new Match();
        m.arena = a;
        m.test = test;
        m.teams.add(new ArrayList<>(t1));
        m.teams.add(new ArrayList<>(t2));
        arenas[a] = m;
        for (Player p : m.players()) {
            p.closeInventory();
            toLobby(p);
            p.getInventory().clear();
            p.teleport(center(a).add(0, 0, m.side(p.getUniqueId()) == 0 ? -20 : 20));
        }
        phase(m, 0);
    }

    // fases: 0 capitan, 1 banea equipo 1, 2 banea equipo 2, 3 kit de desempate, 4 luchador, 5 pelea
    void phase(Match m, int f) {
        m.phase = f;
        m.votes.clear();
        m.time = 20;
        for (int s = 0; f > 0 && s < 2; s++) { // si el capitan se fue, se elige otro
            List<UUID> t = m.teams.get(s);
            if (!t.isEmpty() && !t.contains(m.leader[s])) m.leader[s] = t.get(rnd.nextInt(t.size()));
        }
        String[] txt = {"Voten por el capitan.", "El capitan del equipo 1 banea un kit.", "El capitan del equipo 2 banea un kit.",
                "Voten el kit de DESEMPATE (se usa si van 2-2).", "Voten quien pelea."};
        m.say(txt[f]);
        for (Player p : m.players()) openVote(m, p);
    }

    boolean mustVote(Match m, UUID u) {
        if (m.phase >= FIGHT || m.votes.containsKey(u)) return false;
        return (m.phase != 1 && m.phase != 2) || u.equals(m.leader[m.phase - 1]);
    }

    void openVote(Match m, Player p) {
        if (!mustVote(m, p.getUniqueId())) return;
        int side = m.side(p.getUniqueId()), f = m.phase;
        boolean kits = f >= 1 && f <= 3;
        Menu v = menu(f == 0 ? "§8Vota al capitan" : f == 3 ? "§8Kit de desempate" : kits ? "§8Banea un kit" : "§8Quien pelea?", 27);
        v.vote = true;
        int n = kits ? KITS.length : m.teams.get(side).size();
        for (int i = 0; i < n; i++) {
            if (kits && m.banned.contains(i)) continue;
            int choice = i;
            ItemStack icon = kits ? item(ICONS[i], 1, "§e" + KITS[i]) : head(m.teams.get(side).get(i));
            button(v, 10 + i, icon, x -> {
                if (m.over || m.phase != f) return;
                m.votes.put(x.getUniqueId(), choice);
                x.closeInventory();
                x.sendMessage("§aVoto guardado.");
            });
        }
        p.openInventory(v.inv);
    }

    List<Integer> freeKits(Match m) {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < KITS.length; i++) if (!m.banned.contains(i) && i != m.tie && !m.used.contains(i)) l.add(i);
        return l;
    }

    void advance(Match m) {
        if (m.phase == 0) {
            for (int s = 0; s < 2; s++) m.leader[s] = winner(m, s);
            phase(m, 1);
        } else if (m.phase <= 2) {
            UUID l = m.leader[m.phase - 1];
            Integer v = l == null ? null : m.votes.get(l);
            if (v == null) v = freeKits(m).get(rnd.nextInt(freeKits(m).size()));
            m.banned.add(v);
            m.say("Kit baneado: §c" + KITS[v]);
            phase(m, m.phase + 1);
        } else if (m.phase == 3) {
            int[] c = new int[KITS.length];
            m.votes.values().forEach(v -> c[v]++);
            List<Integer> best = new ArrayList<>();
            int max = -1;
            for (int i : freeKits(m)) {
                if (c[i] > max) { max = c[i]; best.clear(); }
                if (c[i] == max) best.add(i);
            }
            m.tie = best.get(rnd.nextInt(best.size()));
            m.say("Kit de desempate: §e" + KITS[m.tie]);
            phase(m, 4);
        } else {
            for (int s = 0; s < 2; s++) m.fighter[s] = winner(m, s);
            m.phase = FIGHT;
            startRound(m);
        }
    }

    UUID winner(Match m, int side) {
        List<UUID> t = m.teams.get(side);
        if (t.isEmpty()) return null;
        int[] c = new int[t.size()];
        for (UUID u : t) {
            Integer v = m.votes.get(u);
            if (v != null && v < c.length) c[v]++;
        }
        List<UUID> best = new ArrayList<>();
        int max = Arrays.stream(c).max().getAsInt();
        for (int i = 0; i < c.length; i++) if (c[i] == max) best.add(t.get(i));
        return best.get(rnd.nextInt(best.size()));
    }

    void tick() {
        world.setTime(6000);
        world.setStorm(false);
        while (cola.size() >= 2 && freeArena() >= 0) {
            Equipo a = cola.remove(0), b = cola.remove(0);
            start(freeArena(), a.members, b.members, false);
        }
        for (Match m : arenas) {
            if (m == null || m.over) continue;
            if (m.between) {
                if (--m.time <= 0 && ready[m.arena]) startRound(m);
                continue;
            }
            m.time--;
            if (m.phase < FIGHT) {
                if (m.time > 0 && m.players().stream().anyMatch(p -> mustVote(m, p.getUniqueId()))) continue;
                advance(m);
            } else if (m.time > 0) {
                m.say("Empieza en " + m.time + "...");
            } else if (m.time == 0) {
                m.say("§a¡PELEEN!");
            }
        }
    }

    void startRound(Match m) {
        boolean decider = m.score[0] == 2 && m.score[1] == 2;
        if (decider) {
            for (int s = 0; s < 2; s++) if (m.teams.get(s).contains(m.leader[s])) m.fighter[s] = m.leader[s];
            m.kit = m.tie;
            m.say("§6¡DESEMPATE! Juegan los capitanes.");
        } else {
            List<Integer> free = freeKits(m);
            m.kit = free.get(rnd.nextInt(free.size()));
            m.used.add(m.kit);
        }
        m.between = false;
        m.time = 6;
        for (Player p : m.players()) {
            p.closeInventory();
            if (p.getUniqueId().equals(m.fighter[0]) || p.getUniqueId().equals(m.fighter[1])) {
                clean(p);
                p.setGameMode(GameMode.SURVIVAL);
                Location l = center(m.arena).add(0, 0, m.side(p.getUniqueId()) == 0 ? -25 : 25);
                l.setYaw(m.side(p.getUniqueId()) == 0 ? 0 : 180);
                p.teleport(l);
                giveKit(p, m.kit);
            } else p.setGameMode(GameMode.SPECTATOR);
        }
        if (m.fighter[1] == null) { // modo prueba sin rival
            if (m.dummy != null) m.dummy.remove();
            m.dummy = world.spawn(center(m.arena).add(0, 0, 25), Husk.class, h -> {
                h.setAI(false);
                h.setCustomName("§cRival de prueba");
                h.setRemoveWhenFarAway(false);
            });
        }
        m.say("Kit: §e" + KITS[m.kit] + "§f. Pelea: " + name(m.fighter[0]) + " vs "
                + (m.fighter[1] == null ? "Rival de prueba" : name(m.fighter[1])));
    }

    void roundWin(Match m, int side) {
        if (m.over || m.between) return;
        m.score[side]++;
        m.say("Marcador: §b" + m.score[0] + " §f- §c" + m.score[1]);
        if (m.score[side] >= 3) { end(m, side); return; }
        m.between = true;
        m.time = 5;
        for (Player p : m.players()) {
            if (p.getUniqueId().equals(m.fighter[0]) || p.getUniqueId().equals(m.fighter[1])) {
                clean(p);
                p.setGameMode(GameMode.SPECTATOR);
            }
        }
        rebuild(m.arena);
    }

    void end(Match m, int winnerSide) {
        if (m.over) return;
        m.over = true;
        if (!m.test && winnerSide >= 0) { // las pruebas y canceladas no cuentan
            for (int side = 0; side < 2; side++) for (UUID u : m.teams.get(side)) {
                stat(u, "jugadas");
                stat(u, side == winnerSide ? "ganadas" : "perdidas");
            }
            saveConfig();
        }
        UUID w = winnerSide < 0 ? null : m.fighter[winnerSide];
        m.say(winnerSide < 0 ? "Partida cancelada." : "§aGana " + (w == null ? "el rival" : name(w)) + " y su equipo!");
        Bukkit.getScheduler().runTaskLater(this, () -> {
            for (Player p : m.players()) toLobby(p);
            for (UUID u : new ArrayList<>(watching.keySet()))
                if (match(watching.get(u)) == m && Bukkit.getPlayer(u) != null) toLobby(Bukkit.getPlayer(u));
            if (m.dummy != null) m.dummy.remove();
            arenas[m.arena] = null;
            rebuild(m.arena);
        }, 100);
    }

    // ---------- STATS (se guardan en plugins/YiyisChamps/config.yml) ----------
    void stat(UUID u, String key) {
        String path = "stats." + u + "." + key;
        getConfig().set(path, getConfig().getInt(path) + 1);
    }

    void showStats(Player viewer, OfflinePlayer t) {
        String base = "stats." + t.getUniqueId() + ".";
        viewer.sendMessage("§6§lStats de " + t.getName());
        viewer.sendMessage("§fPartidas jugadas: §e" + getConfig().getInt(base + "jugadas"));
        viewer.sendMessage("§fPartidas ganadas: §a" + getConfig().getInt(base + "ganadas"));
        viewer.sendMessage("§fPartidas perdidas: §c" + getConfig().getInt(base + "perdidas"));
        viewer.sendMessage("§fKills: §b" + getConfig().getInt(base + "kills"));
    }

    // ---------- COMANDOS ----------
    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        if (!(s instanceof Player p)) return true;
        Match mine = match(p.getUniqueId());
        switch (c.getName()) {
            case "stats" -> {
                OfflinePlayer t = args.length > 0 ? Bukkit.getOfflinePlayerIfCached(String.join(" ", args)) : p;
                if (t == null) p.sendMessage("§cEse jugador no ha entrado al servidor.");
                else showStats(p, t);
            }
            case "teams" -> { if (mine == null) teamMenu(p); }
            case "lobby" -> { if (mine == null) toLobby(p); }
            case "spectate" -> {
                if (mine != null) return true;
                if (args.length > 0 && args[0].equalsIgnoreCase("salir")) { toLobby(p); return true; }
                Player t = args.length > 0 ? Bukkit.getPlayer(args[0]) : null;
                if (t == null || match(t.getUniqueId()) == null) { p.sendMessage("§cUso: /spectate <jugador en partida> | salir"); return true; }
                watching.put(p.getUniqueId(), t.getUniqueId());
                p.getInventory().clear();
                p.setGameMode(GameMode.SPECTATOR);
                p.teleport(center(match(t.getUniqueId()).arena).add(0, 10, 0));
            }
            case "probar" -> {
                if (args.length > 0 && args[0].equalsIgnoreCase("salir")) {
                    if (mine != null && mine.test) end(mine, -1); else if (mine == null) toLobby(p);
                } else if (mine != null) {
                    p.sendMessage("§cYa estas en partida.");
                } else if (args.length > 1 && args[0].equalsIgnoreCase("kit")) {
                    String k = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                    for (int i = 0; i < KITS.length; i++) if (KITS[i].equalsIgnoreCase(k)) {
                        p.setGameMode(GameMode.SURVIVAL);
                        giveKit(p, i);
                        return true;
                    }
                    p.sendMessage("§cKits: " + String.join(", ", KITS));
                } else {
                    Player t = args.length > 0 ? Bukkit.getPlayer(args[0]) : null;
                    if (t == p || (t != null && match(t.getUniqueId()) != null)) return true;
                    int a = freeArena();
                    if (a < 0) p.sendMessage("§cLas arenas se estan preparando.");
                    else start(a, List.of(p.getUniqueId()), t == null ? List.of() : List.of(t.getUniqueId()), true);
                }
            }
        }
        return true;
    }

    // ---------- EVENTOS ----------
    @EventHandler public void spawns(CreatureSpawnEvent e) {
        if (e.getLocation().getWorld().equals(world) && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL) e.setCancelled(true);
    }

    @EventHandler public void join(PlayerJoinEvent e) { toLobby(e.getPlayer()); }

    @EventHandler public void quit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID u = p.getUniqueId();
        Match m = match(u);
        if (m != null) {
            if (!m.over && m.phase == FIGHT && (u.equals(m.fighter[0]) || u.equals(m.fighter[1]))) end(m, u.equals(m.fighter[0]) ? 1 : 0);
            m.teams.forEach(t -> t.remove(u));
            m.votes.remove(u);
            if (!m.over && m.phase < FIGHT && (m.teams.get(0).isEmpty() || (!m.test && m.teams.get(1).isEmpty()))) end(m, -1);
            else if (!m.over && m.phase < FIGHT) phase(m, m.phase);
        }
        Equipo t = of(u);
        if (t != null) {
            cola.remove(t);
            if (t.leader.equals(u)) disband(t); else t.members.remove(u);
        }
        watching.remove(u);
        p.getInventory().clear();
    }

    @EventHandler public void use(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !e.getAction().name().startsWith("RIGHT")) return;
        if (e.getItem() != null && e.getItem().getType() == Material.NETHER_STAR && match(e.getPlayer().getUniqueId()) == null) {
            e.setCancelled(true);
            queue(e.getPlayer());
        }
    }

    @EventHandler public void click(InventoryClickEvent e) {
        Player p = (Player) e.getWhoClicked();
        if (e.getView().getTopInventory().getHolder() instanceof Menu m) {
            e.setCancelled(true);
            Consumer<Player> a = e.getRawSlot() < m.inv.getSize() ? m.actions.get(e.getRawSlot()) : null;
            if (a != null) Bukkit.getScheduler().runTask(this, () -> a.accept(p));
        } else if (match(p.getUniqueId()) == null && p.getGameMode() != GameMode.CREATIVE) e.setCancelled(true);
    }

    @EventHandler public void close(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Menu v && v.vote) {
            Player p = (Player) e.getPlayer();
            Bukkit.getScheduler().runTaskLater(this, () -> {
                Match m = match(p.getUniqueId());
                if (m != null && !m.over && p.isOnline() && !(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)) openVote(m, p);
            }, 20);
        }
    }

    boolean locked(Player p) {
        Match m = match(p.getUniqueId());
        return p.getGameMode() != GameMode.CREATIVE && (m == null || !m.fighting(p.getUniqueId()));
    }

    @EventHandler public void drop(PlayerDropItemEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void swap(PlayerSwapHandItemsEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void food(FoodLevelChangeEvent e) { if (e.getEntity() instanceof Player p && locked(p)) e.setCancelled(true); }

    boolean canEdit(Player p, Block b) {
        if (!p.getWorld().equals(world) || p.getGameMode() == GameMode.CREATIVE) return true;
        return !locked(p) && match(p.getUniqueId()).time <= 0 && insideArena(b.getLocation());
    }

    @EventHandler public void brk(BlockBreakEvent e) { if (!canEdit(e.getPlayer(), e.getBlock())) e.setCancelled(true); }
    @EventHandler public void place(BlockPlaceEvent e) { if (!canEdit(e.getPlayer(), e.getBlock())) e.setCancelled(true); }
    @EventHandler public void bucket(PlayerBucketEmptyEvent e) { if (!canEdit(e.getPlayer(), e.getBlock())) e.setCancelled(true); }
    @EventHandler public void boom(EntityExplodeEvent e) { if (e.getLocation().getWorld().equals(world)) e.blockList().removeIf(b -> !insideArena(b.getLocation())); }
    @EventHandler public void boom2(BlockExplodeEvent e) { if (e.getBlock().getWorld().equals(world)) e.blockList().removeIf(b -> !insideArena(b.getLocation())); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent e) {
        for (Match m : arenas) if (m != null && e.getEntity().equals(m.dummy)) {
            if (e.getFinalDamage() >= ((Husk) m.dummy).getHealth() && m.time <= 0) { e.setCancelled(true); roundWin(m, 0); }
            return;
        }
        if (!(e.getEntity() instanceof Player p) || !p.getWorld().equals(world)) return;
        Match m = match(p.getUniqueId());
        if (m == null || !m.fighting(p.getUniqueId()) || m.time > 0) { e.setCancelled(true); return; }
        if (e.getFinalDamage() < p.getHealth()) return;
        boolean totem = p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
        if (totem && e.getCause() != EntityDamageEvent.DamageCause.VOID) return;
        e.setCancelled(true);
        int loser = m.side(p.getUniqueId());
        clean(p);
        p.setGameMode(GameMode.SPECTATOR);
        UUID killer = m.fighter[1 - loser];
        if (!m.test && killer != null) { stat(killer, "kills"); saveConfig(); }
        roundWin(m, 1 - loser);
    }
}
