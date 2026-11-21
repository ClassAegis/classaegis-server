package io.github.classaegis.server;

import io.github.classaegis.server.auth.Secrets;
import io.github.classaegis.server.device.DeviceService;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.utility.MountableFile;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Docker 不可用时明确跳过；不能把控制器测试冒充真实 Broker 验证。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named="SP_TEST_DB_URL",matches=".+")
@org.testcontainers.junit.jupiter.Testcontainers(disabledWithoutDocker=true)
class BrokerIntegrationIT {
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) { CampusIntegrationIT.properties(r); }
    @LocalServerPort int port; @Autowired Secrets secrets; @Autowired DeviceService devices;
    @Test void realEmqxRejectsAnonymousAndCrossDeviceTopics() throws Exception {
        String sn="EMQX-"+UUID.randomUUID().toString().substring(0,8);
        var code=devices.activationCode("broker-test",10);
        var creds=devices.activate("demo",sn,code.get("activationCode").toString(),"0.1","0.1.0");
        Testcontainers.exposeHostPorts(port);
        String template=Files.readString(Path.of("../deploy/emqx/sp.conf.template"));
        String config="listeners.tcp.default.bind = \"0.0.0.0:1883\"\n"+template.substring(template.indexOf("authentication ="));
        config=config.replace("__BROKER_KEY__",secrets.brokerKey()).replace("http://server:8080","http://host.testcontainers.internal:"+port);
        Path file=Files.createTempFile("sp-emqx-",".conf"); Files.writeString(file,config);
        try(var broker=new GenericContainer<>("emqx/emqx:5.8").withExposedPorts(1883).withCopyFileToContainer(MountableFile.forHostPath(file),"/opt/emqx/etc/emqx.conf").withStartupTimeout(Duration.ofMinutes(2))) {
            broker.start(); String uri="tcp://"+broker.getHost()+":"+broker.getMappedPort(1883);
            try(var client=new MqttClient(uri,"anonymous-"+UUID.randomUUID(),new MemoryPersistence())) {
                assertThatThrownBy(()->client.connect(new MqttConnectOptions())).isInstanceOf(MqttException.class);
            }
            try(var client=new MqttClient(uri,sn,new MemoryPersistence())) {
                var options=new MqttConnectOptions(); options.setUserName(sn); options.setPassword(creds.get("mqttToken").toString().toCharArray()); options.setConnectionTimeout(5);
                client.connect(options); client.subscribe("classaegis/demo/"+sn+"/cmd/down",1);
                assertThatThrownBy(()->client.subscribe("classaegis/demo/OTHER/cmd/down",1)).isInstanceOf(MqttException.class);
                if(client.isConnected()) client.disconnect();
            }
        } finally { Files.deleteIfExists(file); }
    }
}
