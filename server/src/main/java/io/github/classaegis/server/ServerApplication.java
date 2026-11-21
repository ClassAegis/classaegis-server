package io.github.classaegis.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableConfigurationProperties(SpProperties.class)
public class ServerApplication {
    public static void main(String[] args) {
        if(java.util.Arrays.asList(args).contains("--restore-backup") || java.util.Arrays.asList(args).contains("--prepare-restore-db")) {
            try {
                if(java.util.Arrays.asList(args).contains("--prepare-restore-db")) io.github.classaegis.server.operations.BackupRestoreTool.prepare(System.getenv());
                else io.github.classaegis.server.operations.BackupRestoreTool.run(System.getenv());
            } catch(Exception e) { throw new IllegalStateException("Offline backup operation failed",e); }
            return;
        }
        var context=SpringApplication.run(ServerApplication.class, args);
        if(java.util.Arrays.asList(args).contains("--init-admin")) context.close();
    }
}
