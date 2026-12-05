package com.busres;

import com.busres.config.AppConfig;
import com.busres.db.Database;
import com.busres.web.WebServer;

import java.nio.file.Path;
import java.time.Clock;

/** Entry point: loads configuration, connects to MySQL and starts the web server. */
public final class App {
    private App() {
    }

    public static void main(String[] args) {
        Path configFile = Path.of(args.length > 0 ? args[0] : "config/application.properties");
        try {
            AppConfig config = AppConfig.load(configFile);
            Database database = new Database(config);
            WebServer server = new WebServer(config, database, Clock.system(config.zone()));
            server.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                server.stop();
                database.close();
            }));
            System.out.println("Bus Reservation System running at http://"
                    + config.serverHost() + ":" + server.port() + "/");
            if (!config.adminEnabled()) {
                System.out.println("NOTE: admin dashboard is disabled. Set admin.password (8+ characters).");
            }
        } catch (Exception e) {
            System.err.println("Startup failed: " + e.getMessage());
            System.err.println("Check " + configFile.toAbsolutePath() + " and that MySQL is running.");
            System.exit(1);
        }
    }
}
