package com.yagay.ysuite.dynamic;
import android.security.keystore.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Task-bound sealed authorization header; never logged, exported or sent to another origin. */
final class TransferSecret {
    private static final String KEY="suite_transfer_auth_v1";
    private static synchronized SecretKey key()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        var current=store.getKey(KEY,null);if(current instanceof SecretKey s)return s;
        KeyGenerator generator=KeyGenerator.getInstance("AES","AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return generator.generateKey();
    }
    static String seal(String id,String auth)throws Exception{
        if(auth.isEmpty())return "";
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
        byte[] bytes=cipher.doFinal(auth.getBytes(StandardCharsets.UTF_8)),iv=cipher.getIV(),out=new byte[iv.length+bytes.length];System.arraycopy(iv,0,out,0,iv.length);System.arraycopy(bytes,0,out,iv.length,bytes.length);
        return Base64.encodeToString(out,Base64.NO_WRAP);
    }
    static String open(String id,String sealed)throws Exception{
        if(sealed.isEmpty())return "";byte[] bytes=Base64.decode(sealed,Base64.NO_WRAP);if(bytes.length<29)throw new IllegalArgumentException("credential");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,bytes,0,12));cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(bytes,12,bytes.length-12),StandardCharsets.UTF_8);
    }
}
