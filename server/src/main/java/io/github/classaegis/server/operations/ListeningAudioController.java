package io.github.classaegis.server.operations;

import io.github.classaegis.server.command.CommandPolicy;
import io.github.classaegis.server.common.ApiException;
import io.github.classaegis.server.common.Db;
import io.github.classaegis.server.device.DeviceService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;

@RestController
public class ListeningAudioController {
    private final ListeningAudio audio;
    private final DeviceService devices;

    public ListeningAudioController(ListeningAudio audio,DeviceService devices) {
        this.audio=audio;
        this.devices=devices;
    }

    @GetMapping("/api/v1/ops/listening-audio")
    public Object list() { return audio.list(); }

    @PostMapping(path="/api/v1/ops/listening-audio",consumes="audio/wav")
    public Object save(@RequestParam String name,HttpServletRequest request,Authentication auth) throws IOException {
        var bytes=request.getInputStream().readNBytes(CommandPolicy.LISTENING_LIMIT+1);
        if(bytes.length>CommandPolicy.LISTENING_LIMIT) throw new ApiException(413,"E_PAYLOAD_TOO_LARGE","PCM WAV 最长 5 分钟");
        return audio.save(name,bytes,auth.getName());
    }

    @GetMapping("/api/v1/device-channel/{sn}/listening-audio/{assetId}")
    public ResponseEntity<byte[]> download(@PathVariable String sn,@PathVariable String assetId,@RequestParam String messageId,
        @RequestHeader(value="Authorization",defaultValue="") String auth) {
        if(!auth.startsWith("Bearer ")) throw ApiException.auth();
        String device=Db.str(devices.authenticate(sn,auth.substring(7)),"device_id");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/wav")).cacheControl(CacheControl.noStore())
            .body(audio.download(device,messageId,assetId));
    }
}
