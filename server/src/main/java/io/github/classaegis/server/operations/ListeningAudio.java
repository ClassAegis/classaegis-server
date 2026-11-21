package io.github.classaegis.server.operations;

import io.github.classaegis.server.audit.AuditService;
import io.github.classaegis.server.command.CommandPolicy;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Arrays;
import java.util.Base64;
import java.io.ByteArrayOutputStream;

@Service
public class ListeningAudio {
    private final OpsSupport ops;
    private final AuditService audit;

    public ListeningAudio(OpsSupport ops, AuditService audit) {
        this.ops = ops;
        this.audit = audit;
    }

    public Object list() {
        return ops.db.list("SELECT id,name,sha256,byte_size,created_at FROM listening_audio WHERE school_id=? ORDER BY created_at DESC,id",ops.school.id());
    }

    @Transactional
    public Object save(String name, byte[] wav, String actor) {
        if(name==null || name.isBlank() || name.length()>100 || name.indexOf(0)>=0) throw ApiException.invalid("素材名称无效");
        CommandPolicy.validatePcmWav(wav,CommandPolicy.LISTENING_LIMIT);
        String digest;
        try { digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(wav)); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        ops.lockSchool();
        var school=ops.school.id();
        var prior=ops.db.one("SELECT id,name,sha256,byte_size FROM listening_audio WHERE school_id=? AND sha256=? FOR UPDATE",school,digest);
        if(prior!=null) return prior;
        if(ops.db.count("SELECT COALESCE(SUM(byte_size),0) FROM listening_audio WHERE school_id=?",school)+wav.length>100L*1024*1024)
            throw ApiException.invalid("听力素材库容量上限为 100 MiB");
        String id=Db.id();
        ops.db.update("INSERT INTO listening_audio(id,school_id,name,sha256,byte_size,created_at) VALUES(?,?,?,?,?,?)",
            id,school,name.strip(),digest,wav.length,Db.now());
        int chunkSize=384*1024;
        for(int offset=0;offset<wav.length;offset+=chunkSize) {
            String data=Base64.getEncoder().encodeToString(Arrays.copyOfRange(wav,offset,Math.min(offset+chunkSize,wav.length)));
            ops.db.update("INSERT INTO listening_audio_chunk(audio_id,chunk_index,content_base64) VALUES(?,?,?)",id,offset/chunkSize,data);
        }
        audit.record(actor,"LISTENING_AUDIO_UPLOAD",id,"SUCCESS");
        return Map.of("id",id,"name",name.strip(),"sha256",digest,"byteSize",wav.length);
    }

    public String digest(String id) {
        var row=ops.db.one("SELECT sha256 FROM listening_audio WHERE school_id=? AND id=?",ops.school.id(),id);
        if(row==null) throw new ApiException(404,"E_NOT_FOUND","听力素材不存在");
        return Db.str(row,"sha256");
    }

    public byte[] download(String device,String messageId,String assetId) {
        var row=ops.db.one("""
            SELECT a.byte_size FROM command_target t
            JOIN command_task k ON k.id=t.task_id
            JOIN listening_audio a ON a.school_id=k.school_id AND a.id=?
            WHERE t.device_id=? AND t.msg_id=? AND t.dispatch_allowed=TRUE
              AND t.status IN ('PENDING','DELIVERED','EXECUTING') AND k.school_id=?
              AND k.type='PLAY_LISTENING' AND k.expires_at>?
              AND JSON_UNQUOTE(JSON_EXTRACT(k.payload,'$.assetId'))=a.id
              AND JSON_UNQUOTE(JSON_EXTRACT(k.payload,'$.sha256'))=a.sha256
            """,assetId,device,messageId,ops.school.id(),Db.now());
        if(row==null) throw ApiException.denied();
        var audio=new ByteArrayOutputStream((int)Db.num(row,"byte_size"));
        for(var chunk:ops.db.list("SELECT content_base64 FROM listening_audio_chunk WHERE audio_id=? ORDER BY chunk_index",assetId))
            audio.writeBytes(Base64.getDecoder().decode(Db.str(chunk,"content_base64")));
        if(audio.size()!=Db.num(row,"byte_size")) throw new IllegalStateException("incomplete listening audio");
        return audio.toByteArray();
    }
}
