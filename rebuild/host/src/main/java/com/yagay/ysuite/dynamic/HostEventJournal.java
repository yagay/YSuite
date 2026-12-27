package com.yagay.ysuite.dynamic;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import com.yagay.common.sdk.YCommonAndroid;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** Host-private bounded journal. Only ciphertext is written; authenticated metadata is inside it. */
final class HostEventJournal {
    private static final String ALIAS="ysuite_event_journal_v1";
    private static final int MAX=512,PER_PLUGIN=64;
    private static final long TTL=24L*60*60*1000;
    record Item(String id,String pkg,String pluginId,long version,long epoch,String type,String payload,long time){
        boolean matches(PluginCatalog.Entry entry){return pkg.equals(entry.pkg())&&pluginId.equals(entry.id())&&version==entry.version()&&epoch==entry.epoch();}
    }
    private static File dir(Context c)throws IOException{
        File d=new File(c.getNoBackupFilesDir(),"event-journal");
        if(!d.isDirectory()&&!d.mkdirs())throw new IOException("journal directory");
        return d;
    }
    private static SecretKey key()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return kg.generateKey();
    }
    static synchronized Item append(Context c,PluginCatalog.Entry e,String type,String payload)throws Exception{
        List<Item> existing=read(c);
        if(existing.size()>=MAX||existing.stream().filter(x->x.matches(e)).count()>=PER_PLUGIN)throw new IOException("journal capacity");
        String id=UUID.randomUUID().toString().replace("-","");
        JSONObject event=new JSONObject(payload);event.put("_deliveryId",id);
        Item item=new Item(id,e.pkg(),e.id(),e.version(),e.epoch(),type,event.toString(),System.currentTimeMillis());
        JSONObject j=new JSONObject().put("id",id).put("pkg",item.pkg).put("plugin",item.pluginId).put("version",item.version).put("epoch",item.epoch)
            .put("type",type).put("payload",item.payload).put("time",item.time);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
        byte[] iv=cipher.getIV(),encrypted=cipher.doFinal(j.toString().getBytes(StandardCharsets.UTF_8));
        if(iv.length!=12)throw new IOException("journal IV");
        AtomicFile file=new AtomicFile(new File(dir(c),id+".evt"));FileOutputStream out=null;
        try{out=file.startWrite();out.write(iv);out.write(encrypted);file.finishWrite(out);}
        catch(Exception failure){if(out!=null)file.failWrite(out);throw failure;}
        return item;
    }
    static synchronized List<Item> read(Context c)throws Exception{
        File[] files=dir(c).listFiles((d,n)->n.matches("[0-9a-f]{32}\\.evt"));
        if(files==null)return List.of();
        List<Item> items=new ArrayList<>();
        for(File f:files){
            String id=f.getName().substring(0,32);
            try{
                if(f.length()<29||f.length()>65536)throw new IOException("invalid encrypted event length");
                byte[] bytes=new AtomicFile(f).readFully();
                Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Arrays.copyOf(bytes,12)));
                cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
                JSONObject j=new JSONObject(new String(cipher.doFinal(Arrays.copyOfRange(bytes,12,bytes.length)),StandardCharsets.UTF_8));
                long time=j.getLong("time");
                if(!id.equals(j.getString("id"))||time>System.currentTimeMillis()+60000||System.currentTimeMillis()-time>TTL){remove(c,id);continue;}
                items.add(new Item(id,j.getString("pkg"),j.getString("plugin"),j.getLong("version"),j.getLong("epoch"),j.getString("type"),j.getString("payload"),time));
            }catch(javax.crypto.AEADBadTagException|org.json.JSONException|IOException invalid){
                remove(c,id);YCommonAndroid.get().log(5,"Invalid encrypted event discarded",null);
            }
        }
        items.sort(Comparator.comparingLong(Item::time).thenComparing(Item::id));return items;
    }
    static synchronized void remove(Context c,String id)throws IOException{
        if(id.matches("[0-9a-f]{32}"))new AtomicFile(new File(dir(c),id+".evt")).delete();
    }
    static synchronized void purge(Context c,PluginCatalog.Entry entry)throws Exception{
        for(Item item:read(c))if(item.matches(entry))remove(c,item.id);
    }
}
