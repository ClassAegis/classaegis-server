package io.github.classaegis.server.extensions;

import io.github.classaegis.server.common.*;
import io.github.classaegis.server.operations.OpsSupport;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.*;

/** 有界PNG/JPEG素材。只在校内数据库保存，不接受远程地址或可执行SVG。 */
@Service
public class FeatureAssetService {
    private final FeatureSupport f;
    public FeatureAssetService(FeatureSupport f) {this.f=f;}
    public Object list(String kind,int offset,int limit) {
        OpsSupport.page(offset,limit);if(!Set.of("LOCK_WALLPAPER","WINDOW_TEMPLATE","RISK_EVIDENCE").contains(kind))throw ApiException.invalid("素材类型无效");
        return f.page(f.db.list("SELECT id,kind,name,mime,byte_size,sha256,created_at FROM feature_asset WHERE school_id=? AND kind=? ORDER BY created_at DESC,id LIMIT ? OFFSET ?",f.school.id(),kind,limit,offset),f.db.count("SELECT COUNT(*) FROM feature_asset WHERE school_id=? AND kind=?",f.school.id(),kind),offset,limit);
    }
    @Transactional public Object save(JsonNode b,String device,String actor) {
        FeatureSchema.object(b,"requestId","kind","name","mime","base64");String id=OpsSupport.requestId(FeatureSchema.text(b,"requestId",36)),kind=FeatureSchema.choice(b,"kind",device==null?Set.of("LOCK_WALLPAPER","WINDOW_TEMPLATE"):Set.of("RISK_EVIDENCE","WINDOW_TEMPLATE"));
        String name=FeatureSchema.text(b,"name",100),mime=FeatureSchema.choice(b,"mime",Set.of("image/png","image/jpeg")),base64=FeatureSchema.text(b,"base64",360000);f.lock();
        if(device!=null)f.device(device);else f.user(actor);
        var old=f.db.one("SELECT * FROM feature_asset WHERE id=?",id);
        if(old!=null) {
            if(!Db.str(old,"school_id").equals(f.school.id()) || !Objects.equals(old.get("device_id"),device) || !Db.str(old,"request_hash").equals(f.digest(b)))throw new ApiException(409,"E_ASSET_CONFLICT","素材上传标识已使用");
            return metadata(old);
        }
        byte[] bytes;try{bytes=Base64.getDecoder().decode(base64);}catch(Exception e){throw ApiException.invalid("素材Base64无效");}
        validateImage(bytes,mime);
        if(f.db.count("SELECT COUNT(*) FROM feature_asset WHERE school_id=?",f.school.id())>=100 || f.db.count("SELECT COALESCE(SUM(byte_size),0) FROM feature_asset WHERE school_id=?",f.school.id())+bytes.length>20*1024*1024)throw new ApiException(409,"E_ASSET_QUOTA","素材库已达到100项或20MiB限额");
        String sha;try{sha=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}
        f.db.update("INSERT INTO feature_asset(id,school_id,device_id,kind,name,mime,content_base64,byte_size,sha256,request_hash,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)",id,f.school.id(),device,kind,name,mime,base64,bytes.length,sha,f.digest(b),Db.now());
        f.audit.record(actor,"FEATURE_ASSET_UPLOAD",id,"SUCCESS");return metadata(f.db.one("SELECT * FROM feature_asset WHERE id=?",id));
    }
    public static void validateImage(byte[] bytes,String mime) {
        if(bytes.length==0 || bytes.length>256*1024)throw ApiException.invalid("素材须为256KiB以内PNG/JPEG");
        try(var input=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw new IllegalArgumentException();var reader=readers.next();
            try{reader.setInput(input);int w=reader.getWidth(0),h=reader.getHeight(0);String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                if(w<1 || h<1 || w>4096 || h>4096 || (long)w*h>8_000_000 || !(mime.equals("image/png")?format.equals("png"):Set.of("jpeg","jpg").contains(format)))throw new IllegalArgumentException();
                if(reader.read(0)==null)throw new IllegalArgumentException();
            }finally{reader.dispose();}
        }catch(Exception e){throw ApiException.invalid("素材不是有效PNG/JPEG，或尺寸超过4096边长/800万像素");}
    }
    Map<String,Object> metadata(Map<String,Object> row) {var result=new LinkedHashMap<String,Object>();for(String key:List.of("id","kind","name","mime","byte_size","sha256","created_at"))result.put(key,row.get(key));return result;}
    Map<String,Object> asset(String id) {var r=f.db.one("SELECT * FROM feature_asset WHERE id=? AND school_id=?",id,f.school.id());if(r==null)throw new ApiException(404,"E_NOT_FOUND","素材不存在");return r;}
    public Map<String,Object> content(String id) {return asset(id);}
    @Transactional public Object delete(String id,String actor) {
        f.lock();f.user(actor);asset(id);
        long policies=f.db.count("SELECT COUNT(*) FROM feature_policy WHERE school_id=? AND (JSON_UNQUOTE(JSON_EXTRACT(config,'$.lockWallpaperId'))=? OR JSON_CONTAINS(JSON_EXTRACT(config,'$.screenshotTemplateIds'),JSON_QUOTE(?)))",f.school.id(),id,id);
        long reports=f.db.count("SELECT COUNT(*) FROM feature_report WHERE school_id=? AND JSON_UNQUOTE(JSON_EXTRACT(body,'$.evidenceRef'))=?",f.school.id(),id);
        long commands=f.db.count("SELECT COUNT(*) FROM command_task WHERE school_id=? AND type='FEATURE_POLICY_APPLY' AND expires_at>? AND (JSON_UNQUOTE(JSON_EXTRACT(payload,'$.config.lockWallpaperId'))=? OR JSON_CONTAINS(JSON_EXTRACT(payload,'$.config.screenshotTemplateIds'),JSON_QUOTE(?)))",f.school.id(),Db.now(),id,id);
        if(policies+reports+commands>0)throw new ApiException(409,"E_ASSET_IN_USE","素材已被策略、证据或有效指令引用，不能删除");
        f.db.update("DELETE FROM feature_asset WHERE id=? AND school_id=?",id,f.school.id());f.audit.record(actor,"FEATURE_ASSET_DELETE",id,"SUCCESS");return Map.of("deleted",true);
    }
    public Map<String,Object> deviceContent(String id,String device) {
        var asset=asset(id);boolean allowed=Objects.equals(asset.get("device_id"),device);
        // 设备只能读取已签名下发给自己的素材快照，不因策略草稿指定了设备就获得读取权。
        if(!allowed)for(var row:f.db.list("SELECT k.payload FROM command_task k JOIN command_target t ON t.task_id=k.id WHERE k.school_id=? AND k.type='FEATURE_POLICY_APPLY' AND t.device_id=? AND k.expires_at>?",f.school.id(),device,Db.now())) {
            var config=f.json.read(Db.str(row,"payload")).path("config");if(config.path("lockWallpaperId").asText().equals(id))allowed=true;
            for(var n:config.path("screenshotTemplateIds"))if(n.asText().equals(id))allowed=true;
        }
        if(!allowed)throw ApiException.denied();return Map.of("id",id,"mime",asset.get("mime"),"base64",asset.get("content_base64"),"sha256",asset.get("sha256"));
    }
}
