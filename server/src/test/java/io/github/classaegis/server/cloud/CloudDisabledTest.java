package io.github.classaegis.server.cloud;

import io.github.classaegis.server.SpProperties;
import io.github.classaegis.server.common.Db;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;

class CloudDisabledTest {
    @Test void disabledCloudWorkersDoNotQueryTheDatabase() {
        var db=mock(Db.class);
        var props=new SpProperties("demo","Demo",null,null,null,null,
            new SpProperties.Cloud(false,"","",30000,1000,300000,30000,false));
        var coordinator=new CloudCoordinator(db,null,null,props,null,null,null,null,null);
        try {
            for(int i=0;i<20;i++) coordinator.tick();
            verifyNoInteractions(db);
        } finally { coordinator.close(); }
    }
}
