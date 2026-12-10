package com.yt.ai;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

final class ModelCredentials {
    private final byte[] key;
    private final SecureRandom random=new SecureRandom();
    ModelCredentials(String encoded) {
        key=encoded.isEmpty()?new byte[0]:Base64.getDecoder().decode(encoded);
        if(key.length!=0 && key.length!=32) throw new IllegalArgumentException("MODEL_CREDENTIAL_KEY 应为 32 字节");
    }
    private Cipher cipher(int mode,long scopeId,byte[] iv) throws GeneralSecurityException {
        if(key.length!=32) throw new IllegalStateException("模型凭据加密密钥尚未配置");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(scopeId).array());
        return cipher;
    }
    byte[] seal(long scope,String value) {
        byte[] iv=new byte[12]; random.nextBytes(iv);
        try {
            byte[] ciphertext=cipher(Cipher.ENCRYPT_MODE,scope,iv).doFinal(value.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(12+ciphertext.length).put(iv).put(ciphertext).array();
        } catch(GeneralSecurityException e) {throw new IllegalStateException("模型凭据加密失败");}
    }
    String open(long scope,byte[] sealed) {
        ByteBuffer input=ByteBuffer.wrap(sealed);byte[] iv=new byte[12];input.get(iv);
        byte[] ciphertext=new byte[input.remaining()];input.get(ciphertext);
        try {return new String(cipher(Cipher.DECRYPT_MODE,scope,iv).doFinal(ciphertext),StandardCharsets.UTF_8);}
        catch(GeneralSecurityException e) {throw new IllegalStateException("模型凭据读取失败");}
    }
}
