package de.jakomi1.crystalreload;

import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.entrypoint.Entrypoint;
import io.papermc.paper.plugin.entrypoint.EntrypointHandler;
import io.papermc.paper.plugin.entrypoint.dependency.MetaDependencyTree;
import io.papermc.paper.plugin.provider.PluginProvider;
import io.papermc.paper.plugin.provider.type.PluginFileType;
import io.papermc.paper.plugin.storage.ServerPluginProviderStorage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarFile;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ReloadManager {

    public static final String STAGED_DIRECTORY = ".reload";
    public static final String LEGACY_STAGED_DIRECTORY = "reload";
    private static final String FROZEN_KEY = "crystal.reload.frozen";

    private final JavaPlugin plugin;
    private final AtomicBoolean reloadInProgress = new AtomicBoolean(false);

    public ReloadManager(JavaPlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public void registerFreezeListener() {
        Bukkit.getPluginManager().registerEvents(new ReloadFreezeListener(this), plugin);
    }

    public boolean isReloadInProgress() { return reloadInProgress.get(); }
    public boolean beginReload() { return reloadInProgress.compareAndSet(false, true); }
    public void endReload() { reloadInProgress.set(false); }

    @SuppressWarnings("unchecked")
    private static Set<UUID> frozen() {
        Object existing = System.getProperties().get(FROZEN_KEY);
        if (existing instanceof Set<?> set) return (Set<UUID>) set;
        Set<UUID> created = ConcurrentHashMap.newKeySet();
        Object previous = System.getProperties().putIfAbsent(FROZEN_KEY, created);
        return previous instanceof Set<?> set ? (Set<UUID>) set : created;
    }

    public boolean isFrozen(Player player) { return player != null && frozen().contains(player.getUniqueId()); }
    public boolean isFreezeActive() { return !frozen().isEmpty(); }
    public void freeze(Player player) { if (player != null) frozen().add(player.getUniqueId()); }
    public void freezeOnline() { for (Player player : Bukkit.getOnlinePlayers()) frozen().add(player.getUniqueId()); }
    public void unfreezeAll() { frozen().clear(); }

    public void freezeAndCloseInventories() {
        freezeOnline();
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().run(plugin, task -> {
                try { if (player.isOnline()) player.closeInventory(); }
                catch (Throwable t) { plugin.getLogger().warning("GUI von " + player.getName() + " konnte vor Reload nicht geschlossen werden: " + t.getMessage()); }
            }, null);
        }
    }

    public File findStagedJar(String pluginName) {
        if (pluginName == null || pluginName.isBlank()) return null;
        String override = System.getProperty("crystal.reload.jar");
        if (override != null && !override.isBlank()) {
            File file = new File(override);
            if (file.isFile()) return file;
        }
        File pluginsDirectory = pluginsDirectory();
        List<File> candidates = new ArrayList<>();
        if (pluginsDirectory != null) collectCandidates(new File(pluginsDirectory, STAGED_DIRECTORY), pluginName, candidates);
        File serverDirectory = pluginsDirectory != null ? pluginsDirectory.getParentFile() : null;
        collectCandidates(serverDirectory == null ? null : new File(serverDirectory, LEGACY_STAGED_DIRECTORY), pluginName, candidates);
        collectCandidates(new File(Bukkit.getWorldContainer(), LEGACY_STAGED_DIRECTORY), pluginName, candidates);
        collectCandidates(new File(new File(System.getProperty("user.dir", ".")), LEGACY_STAGED_DIRECTORY), pluginName, candidates);
        if (candidates.isEmpty()) return null;
        candidates.sort(Comparator.comparingLong(File::lastModified).reversed());
        return candidates.get(0);
    }

    private void collectCandidates(File directory, String pluginName, List<File> out) {
        if (directory == null || !directory.isDirectory()) return;
        File[] files = directory.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (files == null) return;
        String wanted = pluginName.toLowerCase(Locale.ROOT);
        for (File file : files) {
            if (!file.isFile()) continue;
            String jarPluginName = readPluginName(file);
            if (jarPluginName != null && jarPluginName.equalsIgnoreCase(pluginName)) { out.add(file); continue; }
            String base = stripJarSuffix(file.getName()).toLowerCase(Locale.ROOT);
            if (matchesName(base, wanted)) out.add(file);
        }
    }

    private static boolean matchesName(String base, String wanted) {
        if (base.equals(wanted)) return true;
        if (base.startsWith(wanted + "-") || base.startsWith(wanted + "_") || base.startsWith(wanted + " ") || base.startsWith(wanted + ".")) return true;
        return base.contains(wanted);
    }

    private static String stripJarSuffix(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(".jar") ? name.substring(0, name.length() - 4) : name;
    }

    private static String readPluginName(File jar) {
        try (JarFile jarFile = new JarFile(jar)) {
            String name = readPluginNameFromEntry(jarFile, "paper-plugin.yml");
            if (name != null) return name;
            return readPluginNameFromEntry(jarFile, "plugin.yml");
        } catch (Throwable ignored) { return null; }
    }

    private static String readPluginNameFromEntry(JarFile jarFile, String entryName) {
        var entry = jarFile.getJarEntry(entryName);
        if (entry == null) return null;
        try (InputStream in = jarFile.getInputStream(entry)) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            for (String line : text.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.toLowerCase(Locale.ROOT).startsWith("name:")) {
                    String value = trimmed.substring(5).trim();
                    if ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'"))) value = value.substring(1, value.length() - 1);
                    return value.isBlank() ? null : value;
                }
            }
            return null;
        } catch (Throwable ignored) { return null; }
    }

    public ReloadResult reload(String pluginName) {
        Plugin target = Bukkit.getPluginManager().getPlugin(pluginName);
        if (!(target instanceof JavaPlugin javaPlugin)) return ReloadResult.failure("Plugin '" + pluginName + "' ist nicht geladen.");
        return reload(javaPlugin);
    }

    public ReloadResult reload(JavaPlugin target) {
        File staged = findStagedJar(target.getName());
        if (staged == null) return ReloadResult.failure("Keine neue Jar für '" + target.getName() + "' in plugins/" + STAGED_DIRECTORY + " gefunden.");
        return hotSwap(target, staged);
    }

    public ReloadResult hotSwap(JavaPlugin oldPlugin, File stagedJar) {
        Object paperPluginManager = null;
        try {
            var craftServerClass = Class.forName("org.bukkit.craftbukkit.CraftServer");
            var paperField = craftServerClass.getDeclaredField("paperPluginManager");
            paperField.setAccessible(true);
            paperPluginManager = paperField.get(Bukkit.getServer());
        } catch (Throwable ignored) {}
        PluginManager pluginManager = paperPluginManager != null ? (PluginManager) paperPluginManager : Bukkit.getPluginManager();
        Logger logger = oldPlugin.getLogger();
        File oldPluginFile = loadedJar(oldPlugin);
        File pluginsDirectory = pluginsDirectory(oldPlugin);
        if (pluginsDirectory == null) return ReloadResult.failure("plugins-Ordner konnte nicht ermittelt werden.");
        String pluginName = oldPlugin.getName();
        if (isLoadedBySystemClassLoader(oldPlugin)) return ReloadResult.failure(pluginName + " liegt im System-ClassLoader (Agent zeigt auf Plugin-Jar). Serverneustart nötig.");

        File runtimeDirectory = new File(pluginsDirectory, STAGED_DIRECTORY);
        File runtimeJar = new File(runtimeDirectory, pluginName + "-" + System.currentTimeMillis() + ".jar");
        logger.info("Hot-Reload: " + pluginName + " wird mit " + stagedJar.getName() + " neu geladen...");

        try { pluginManager.disablePlugin(oldPlugin); }
        catch (Throwable throwable) { logger.log(Level.WARNING, "Hot-Reload: Fehler beim Deaktivieren der alten Instanz.", throwable); }

        removeFromPluginManager(pluginManager, oldPlugin, logger);
        if (pluginManager.getPlugin(pluginName) != null) {
            restoreOldPlugin(pluginManager, oldPluginFile, pluginName, logger);
            return ReloadResult.failure(pluginName + " konnte nicht aus der Plugin-Verwaltung entfernt werden.");
        }
        try {
            Files.createDirectories(runtimeDirectory.toPath());
            move(runtimeJar.toPath(), stagedJar.toPath());
        } catch (Throwable throwable) {
            logger.log(Level.SEVERE, "Hot-Reload: neue Jar konnte nicht nach " + runtimeJar + " verschoben werden.", throwable);
            restoreOldPlugin(pluginManager, oldPluginFile, pluginName, logger);
            return ReloadResult.failure("Neue Jar konnte nicht verschoben werden: " + throwable.getMessage());
        }

        JavaPlugin loaded = null;
        try {
            loaded = loadPaperPlugin(runtimeJar);
            pluginManager.enablePlugin(loaded);
            if (!loaded.isEnabled()) throw new IllegalStateException("Das neue Plugin wurde nicht aktiviert.");
            updateCanonicalJar(pluginsDirectory, pluginName, runtimeJar, logger);
            cleanupRuntimeJars(runtimeDirectory, runtimeJar);
            logger.info("Hot-Reload erfolgreich: " + pluginName + " läuft jetzt aus " + runtimeJar.getName() + ".");
            return ReloadResult.success(pluginName, runtimeJar);
        } catch (Throwable throwable) {
            logger.log(Level.SEVERE, "Hot-Reload fehlgeschlagen. Die alte Jar wird wieder geladen.", throwable);
            if (loaded != null) {
                try { pluginManager.disablePlugin(loaded); } catch (Throwable ignored) {}
                removeFromPluginManager(pluginManager, loaded, logger);
            } else {
                Plugin registered = pluginManager.getPlugin(pluginName);
                if (registered != null && registered != oldPlugin) {
                    try { pluginManager.disablePlugin(registered); } catch (Throwable ignored) {}
                    removeFromPluginManager(pluginManager, registered, logger);
                }
            }
            restoreOldPlugin(pluginManager, oldPluginFile, pluginName, logger);
            return ReloadResult.failure("Hot-Reload fehlgeschlagen: " + throwable.getMessage());
        }
    }

    private File pluginsDirectory() {
        File dataFolder = plugin.getDataFolder();
        File parent = dataFolder != null ? dataFolder.getParentFile() : null;
        if (parent != null && parent.isDirectory()) return parent;
        File plugins = new File(Bukkit.getWorldContainer(), "plugins");
        if (plugins.isDirectory()) return plugins;
        return parent;
    }

    private static File pluginsDirectory(JavaPlugin p) {
        File dataFolder = p.getDataFolder();
        return dataFolder != null ? dataFolder.getParentFile() : null;
    }

    private static File loadedJar(JavaPlugin p) {
        try {
            var codeSource = p.getClass().getProtectionDomain().getCodeSource();
            if (codeSource != null && codeSource.getLocation() != null) {
                File file = new File(codeSource.getLocation().toURI());
                if (file.isFile()) return file;
            }
        } catch (Exception ignored) {}
        File pluginsDirectory = pluginsDirectory(p);
        return pluginsDirectory != null ? new File(pluginsDirectory, p.getName() + ".jar") : null;
    }

    private static boolean isLoadedBySystemClassLoader(JavaPlugin p) {
        ClassLoader systemClassLoader = ClassLoader.getSystemClassLoader();
        if (systemClassLoader == null) return false;
        try { return Class.forName(p.getClass().getName(), false, systemClassLoader) == p.getClass(); }
        catch (ClassNotFoundException | LinkageError ignored) { return false; }
    }

    private static JavaPlugin loadPaperPlugin(File jar) throws Exception {
        JarFile jarFile = new JarFile(jar, true, JarFile.OPEN_READ, JarFile.runtimeVersion());
        boolean providerCreated = false;
        try {
            PluginFileType<?, ?> type = PluginFileType.guessType(jarFile);
            if (type == null) throw new IllegalStateException("Die Jar enthält weder paper-plugin.yml noch plugin.yml: " + jar);
            ProviderCollector collector = new ProviderCollector();
            type.register(collector, jarFile, jar.toPath());
            providerCreated = true;
            PluginProvider<JavaPlugin> provider = collector.pluginProvider;
            if (provider == null) throw new IllegalStateException("Die Jar hat keinen Plugin-Provider erzeugt: " + jar);
            ServerPluginProviderStorage storage = new ServerPluginProviderStorage();
            storage.register(provider);
            storage.enter();
            Plugin loaded = Bukkit.getPluginManager().getPlugin(provider.getMeta().getName());
            if (!(loaded instanceof JavaPlugin javaPlugin)) throw new IllegalStateException("Paper hat keine JavaPlugin-Instanz für " + provider.getMeta().getName() + " registriert.");
            return javaPlugin;
        } finally {
            if (!providerCreated) { try { jarFile.close(); } catch (IOException ignored) {} }
        }
    }

    private static void restoreOldPlugin(PluginManager pluginManager, File oldPluginFile, String pluginName, Logger logger) {
        if (oldPluginFile == null || !oldPluginFile.isFile()) return;
        try {
            JavaPlugin restored = loadPaperPlugin(oldPluginFile);
            pluginManager.enablePlugin(restored);
            logger.warning("Hot-Reload: alte Plugin-Jar wurde wieder aktiviert (" + oldPluginFile.getName() + ").");
        } catch (Throwable throwable) {
            logger.log(Level.SEVERE, "Hot-Reload: auch die alte Plugin-Jar konnte nicht wieder geladen werden. Bitte den Server neu starten.", throwable);
        }
    }

    private static void removeFromPluginManager(PluginManager pluginManager, Plugin plugin, Logger logger) {
        try {
            Object instanceManager = readField(pluginManager, "instanceManager");
            Object registry = instanceManager != null ? instanceManager : pluginManager;
            Object plugins = readField(registry, "plugins");
            if (plugins instanceof Collection<?> collection) collection.remove(plugin);
            Object lookupNames = readField(registry, "lookupNames");
            if (lookupNames instanceof Map<?, ?> map) {
                var iterator = map.entrySet().iterator();
                while (iterator.hasNext()) if (iterator.next().getValue() == plugin) iterator.remove();
            }
            if (instanceManager != null) {
                Object dependencyTree = readField(instanceManager, "dependencyTree");
                if (dependencyTree instanceof MetaDependencyTree tree) tree.remove((PluginMeta) plugin.getPluginMeta());
            }
        } catch (Throwable throwable) {
            logger.log(Level.WARNING, "Hot-Reload: alte Plugin-Instanz konnte nicht vollständig aus der Plugin-Verwaltung entfernt werden.", throwable);
        }
    }

    private static Object readField(Object target, String name) {
        Class<?> type = target.getClass();
        while (type != null) {
            try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(target); }
            catch (NoSuchFieldException ignored) { type = type.getSuperclass(); }
            catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
        }
        return null;
    }

    private static void move(Path target, Path source) throws IOException {
        try { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING); }
    }

    private static void updateCanonicalJar(File pluginsDirectory, String pluginName, File runtimeJar, Logger logger) {
        File canonical = new File(pluginsDirectory, pluginName + ".jar");
        if (canonical.equals(runtimeJar)) return;
        Path temporary = new File(pluginsDirectory, pluginName + ".jar.tmp").toPath();
        try {
            Files.copy(runtimeJar.toPath(), temporary, StandardCopyOption.REPLACE_EXISTING);
            move(canonical.toPath(), temporary);
            logger.info("Hot-Reload: " + canonical.getName() + " für den nächsten Serverstart aktualisiert.");
        } catch (Throwable throwable) {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            logger.info("Hot-Reload: " + canonical.getName() + " ist gerade gesperrt; neue Jar wird beim nächsten Start übernommen. Ursache: " + throwable.getMessage());
        }
    }

    private static void cleanupRuntimeJars(File runtimeDirectory, File keep) {
        File[] files = runtimeDirectory.listFiles((directory, name) -> name.endsWith(".jar") && !name.endsWith(".tmp"));
        if (files == null) return;
        for (File file : files) {
            if (file.equals(keep)) continue;
            try { Files.deleteIfExists(file.toPath()); } catch (IOException ignored) {}
        }
    }

    private static final class ProviderCollector implements EntrypointHandler {
        private PluginProvider<JavaPlugin> pluginProvider;
        @Override @SuppressWarnings("unchecked")
        public <T> void register(Entrypoint<T> entrypoint, PluginProvider<T> provider) {
            if (Entrypoint.PLUGIN.equals(entrypoint)) pluginProvider = (PluginProvider<JavaPlugin>) provider;
        }
        @Override public void enter(Entrypoint<?> entrypoint) {}
    }

    public record ReloadResult(boolean success, String message, File loadedJar) {
        public static ReloadResult success(String pluginName, File loadedJar) { return new ReloadResult(true, pluginName + " wurde erfolgreich neu geladen.", loadedJar); }
        public static ReloadResult failure(String message) { return new ReloadResult(false, message, null); }
    }
}
