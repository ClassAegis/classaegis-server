package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.ApiException;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class FeatureSchemaTest {
    final JsonMapper json=new JsonMapper();
    @Test void unknownFieldsCannotSmuggleScriptsIntoPolicies() {
        assertThatThrownBy(()->FeatureSchema.config("desktop",json.valueToTree(Map.of("assistantVisible",true,"breakLock",true,"disablePasswordUnlock",true,"lockWallpaperId","","script","evil")))).isInstanceOf(ApiException.class);
    }
    @Test void probesRequireBoundedTypedParameters() {
        var p=json.valueToTree(Map.of("host","https://user:secret@example.com","port",443,"protocol","TCP","durationSeconds",10,"maxMbps",50));
        assertThatThrownBy(()->FeatureSchema.config("network",p)).isInstanceOf(ApiException.class);
    }
    @Test void malformedAndNegativeTelemetryIsRejected() {
        assertThatThrownBy(()->FeatureReportService.validate("NETWORK",json.valueToTree(Map.of("taskId",java.util.UUID.randomUUID().toString(),"bandwidthMbps",1,"jitterMs",2,"lossPercent",101)))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->FeatureReportService.validate("USAGE",json.valueToTree(Map.of("teacherId","","subject","语文","durationSeconds",-1,"useCount",1,"blockedCount",0)))).isInstanceOf(ApiException.class);
    }
    @Test void activationPayloadNeverContainsProductKey() {
        assertThatThrownBy(()->FeatureSchema.command("OS_ACTIVATE",json.valueToTree(Map.of("activationKey","ABCDE-FGHIJ-KLMNO-PQRST-UVWXY")))).isInstanceOf(ApiException.class);
        assertThat(FeatureSchema.command("OS_ACTIVATE",json.valueToTree(Map.of("activationRef",java.util.UUID.randomUUID().toString())))).isPositive();
    }
    @Test void imageUploadRejectsHtmlAndWrongMime() throws Exception {
        assertThatThrownBy(()->FeatureAssetService.validateImage("<script>test</script>".getBytes(),"image/png")).isInstanceOf(ApiException.class);
        var out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",out);
        FeatureAssetService.validateImage(out.toByteArray(),"image/png");
        assertThatThrownBy(()->FeatureAssetService.validateImage(out.toByteArray(),"image/jpeg")).isInstanceOf(ApiException.class);
    }
}
