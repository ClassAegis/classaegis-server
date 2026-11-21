package io.github.classaegis.server.mqtt;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.auth.*;
import io.github.classaegis.server.command.*;
import io.github.classaegis.server.common.Json;
import io.github.classaegis.server.device.DeviceService;
import org.eclipse.paho.client.mqttv3.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

class MqttGatewayTest {
    @Test void qosOneAcknowledgmentWaitsForPersistenceAndFailureForcesRedelivery() throws Exception {
        var commands=mock(CommandService.class); var broker=mock(MqttAsyncClient.class);
        when(broker.isConnected()).thenReturn(true);
        var school=mock(SchoolContext.class); when(school.code()).thenReturn("demo");
        var props=new SpProperties("demo","Demo",null,null,null,new SpProperties.Mqtt(false,"tcp://127.0.0.1:1","server","",""),null);
        var gateway=new MqttGateway(props,school,mock(Secrets.class),mock(DeviceService.class),commands,new Json(new ObjectMapper()),mock(DispatchSignal.class));
        ReflectionTestUtils.setField(gateway,"client",broker);
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1); var second=new CountDownLatch(1);
        doAnswer(call->{ entered.countDown(); release.await(5,TimeUnit.SECONDS); return null; }).when(commands).receipt(eq("PC-1"),any());
        try {
            gateway.messageArrived("classaegis/demo/PC-1/cmd/up",message(7));
            assertThat(entered.await(3,TimeUnit.SECONDS)).isTrue();
            verify(broker,never()).messageArrivedComplete(anyInt(),anyInt());
            release.countDown(); await().atMost(Duration.ofSeconds(3)).untilAsserted(()->verify(broker).messageArrivedComplete(7,1));
            doAnswer(call->{ second.countDown(); throw new DataAccessResourceFailureException("test persistence failure"); }).when(commands).receipt(eq("PC-1"),any());
            gateway.messageArrived("classaegis/demo/PC-1/cmd/up",message(8));
            assertThat(second.await(3,TimeUnit.SECONDS)).isTrue();
            await().atMost(Duration.ofSeconds(3)).untilAsserted(()->verify(broker).disconnectForcibly(0,0,false));
            verify(broker,never()).messageArrivedComplete(8,1);
        } finally { release.countDown(); when(broker.isConnected()).thenReturn(false); gateway.stop(); }
    }
    private MqttMessage message(int id) {
        var m=new MqttMessage("{}".getBytes(StandardCharsets.UTF_8)); m.setQos(1); m.setId(id); return m;
    }
}
