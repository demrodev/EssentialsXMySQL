package me.demro.essentialsxmysql.command;

import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import me.demro.essentialsxmysql.EssentialsXMySQL;
import me.demro.essentialsxmysql.bootstrap.Bootstrap;
import me.demro.essentialsxmysql.config.PluginSettings;
import me.demro.essentialsxmysql.config.SyncSettings;
import me.demro.essentialsxmysql.database.DatabaseManager;
import me.demro.essentialsxmysql.model.SyncReport;
import me.demro.essentialsxmysql.sync.SyncService;
import me.demro.essentialsxmysql.util.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.jetbrains.annotations.NotNull;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@RequiredArgsConstructor
public final class EssentialsXMySQLCommand implements CommandExecutor, TabCompleter {

    private static final String PREFIX = "&8[&bEssentialsXMySQL&8] &7";
    private static final String PERMISSION = "essentialsxmysql.admin";
    private static final List<String> SUBCOMMANDS = List.of("sync", "status", "reload");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter
            .ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    @NonNull
    private final Bootstrap bootstrap;

    @Override
    public boolean onCommand(@NotNull CommandSender sender,
                             @NotNull Command command,
                             @NotNull String label,
                             @NotNull String @NotNull [] args) {
        if (!sender.hasPermission(PERMISSION)) {
            ColorUtil.send(sender, PREFIX + "&cНедостаточно прав.");
            return true;
        }

        if (args.length == 0) {
            sendHelp(sender, label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "sync", "now" -> handleSync(sender);
            case "status", "info" -> handleStatus(sender);
            case "reload" -> handleReload(sender);
            default -> sendHelp(sender, label);
        }
        return true;
    }

    private void handleSync(@NotNull CommandSender sender) {
        final SyncService service = bootstrap.getSyncService();
        if (service == null) {
            ColorUtil.send(sender, PREFIX + "&cСервис синхронизации не запущен.");
            return;
        }
        if (service.isSyncInProgress()) {
            ColorUtil.send(sender, PREFIX + "&eСинхронизация уже выполняется, подождите.");
            return;
        }

        ColorUtil.send(sender, PREFIX + "&7Запускаю синхронизацию в фоне...");
        service.requestSync().thenAccept(report -> notifyOnMainThread(sender, report));
    }

    private void handleStatus(@NotNull CommandSender sender) {
        final PluginSettings settings = bootstrap.getSettings();
        final DatabaseManager database = bootstrap.getDatabaseManager();
        final SyncService service = bootstrap.getSyncService();
        if (settings == null || database == null || service == null) {
            ColorUtil.send(sender, PREFIX + "&cПлагин ещё не инициализирован.");
            return;
        }

        ColorUtil.send(sender, "&8&m---------- &r&b EssentialsXMySQL &8&m----------");
        ColorUtil.send(sender, "&7MySQL: &f" + settings.getDatabase().endpoint()
                + " &8(prefix=&f" + settings.getDatabase().getTablePrefix() + "&8)");
        ColorUtil.send(sender, "&7Пул: " + yesNo(database.isInitialized())
                + " &7| схема: " + yesNo(database.isSchemaReady())
                + " &7| синхронизация: " + yesNo(service.isSyncInProgress()));

        final var sync = settings.getSync();
        ColorUtil.send(sender, "&7Автосинхронизация: "
                + (sync.isEnabled()
                    ? "&aвкл &7каждые &f" + sync.intervalDescription()
                    : "&cвыкл")
                + " &7| секции: &f" + sections(sync));

        final var folder = bootstrap.getEssentialsFolder();
        ColorUtil.send(sender, "&7Источник: &f" + (folder == null ? "неизвестно" : folder));

        final SyncReport report = service.getLastReport();
        if (report == null) {
            ColorUtil.send(sender, "&7Последняя синхронизация: &fещё не выполнялась");
        } else {
            ColorUtil.send(sender, "&7Последняя синхронизация: &f"
                    + TIME_FORMAT.format(report.getFinishedAt())
                    + " &8(" + report.getDurationMs() + " мс)");
            ColorUtil.send(sender, "&7Результат: "
                    + (report.isSuccess() ? "&aуспешно" : "&cошибка")
                    + " &8— &f" + report.summary());
            if (report.getError() != null && !report.getError().isBlank()) {
                ColorUtil.send(sender, "&cОшибка: &f" + report.getError());
            }
        }
        ColorUtil.send(sender, "&8&m----------------------------------------");
    }

    private void handleReload(@NotNull CommandSender sender) {
        ColorUtil.send(sender, PREFIX + "&7Перечитываю config.yml...");
        bootstrap.reloadAsync().thenAccept(success ->
                notifyReloadOnMainThread(sender, success));
    }

    private void notifyReloadOnMainThread(@NotNull CommandSender sender,
                                          boolean success) {
        final EssentialsXMySQL plugin = bootstrap.getPlugin();
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (success) {
                ColorUtil.send(sender, PREFIX + "&aКонфигурация перезагружена. "
                        + "Новый цикл синхронизации запущен.");
            } else {
                ColorUtil.send(sender, PREFIX + "&cПерезагрузка не удалась. "
                        + "Причина указана в консоли.");
            }
        });
    }

    private void notifyOnMainThread(@NotNull CommandSender sender,
                                    @NotNull SyncReport report) {
        final EssentialsXMySQL plugin = bootstrap.getPlugin();
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> sendReport(sender, report));
    }

    private void sendReport(@NotNull CommandSender sender, @NotNull SyncReport report) {
        if (!report.isSuccess()) {
            ColorUtil.send(sender, PREFIX + "&cСинхронизация не удалась: &f"
                    + report.getError());
            return;
        }

        ColorUtil.send(sender, PREFIX + "&aГотово за &f" + report.getDurationMs()
                + " мс&a: &f" + report.summary() + "&a.");
        if (report.getFailedFiles() > 0) {
            ColorUtil.send(sender, PREFIX + "&eЧасть файлов не прочитана. "
                    + "Удаление устаревших записей в этом цикле отключено.");
        }
    }

    private void sendHelp(@NotNull CommandSender sender, @NotNull String label) {
        ColorUtil.send(sender, "&8&m---------- &r&b EssentialsXMySQL &8&m----------");
        ColorUtil.send(sender, "&e/" + label + " sync &8— &7запустить синхронизацию сейчас");
        ColorUtil.send(sender, "&e/" + label + " status &8— &7состояние и последний отчёт");
        ColorUtil.send(sender, "&e/" + label + " reload &8— &7перечитать config.yml");
        ColorUtil.send(sender, "&8&m----------------------------------------");
    }

    @Override
    @NotNull
    public List<String> onTabComplete(@NotNull CommandSender sender,
                                      @NotNull Command command,
                                      @NotNull String alias,
                                      @NotNull String @NotNull [] args) {
        if (!sender.hasPermission(PERMISSION) || args.length != 1) {
            return List.of();
        }

        final String prefix = args[0].toLowerCase(Locale.ROOT);
        return SUBCOMMANDS.stream()
                .filter(option -> option.startsWith(prefix))
                .toList();
    }

    @NotNull
    private static String yesNo(boolean value) {
        return value ? "&aда" : "&cнет";
    }

    @NotNull
    private static String sections(@NotNull SyncSettings sync) {
        final StringBuilder builder = new StringBuilder();
        appendSection(builder, "players", sync.isPlayersEnabled());
        appendSection(builder, "warps", sync.isWarpsEnabled());
        appendSection(builder, "kits", sync.isKitsEnabled());
        return builder.isEmpty() ? "нет" : builder.toString();
    }

    private static void appendSection(@NotNull StringBuilder builder,
                                      @NotNull String name,
                                      boolean enabled) {
        if (!enabled) {
            return;
        }
        if (!builder.isEmpty()) {
            builder.append("&7, &f");
        }
        builder.append(name);
    }
}
