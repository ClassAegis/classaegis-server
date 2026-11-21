package io.github.classaegis.server.device;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("device")
public class Device {
    @TableId public String id;
    public String schoolId;
    public String sn;
    public String name;
    public Boolean online;
    public Long lastSeenAt;
    public String agentVersion;
    public String protocolVersion;
    @com.fasterxml.jackson.annotation.JsonRawValue public String capabilities;
    @com.fasterxml.jackson.annotation.JsonRawValue public String metrics;
}
