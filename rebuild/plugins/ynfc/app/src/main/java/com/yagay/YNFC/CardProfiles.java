package com.yagay.YNFC;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Main NfcProfileFile validation and atomic selected-card persistence; no controller file writes. */
final class CardProfiles {
    static CardModel checked(String name,String uid,String sak,String atqa){
        name=name.trim();if(name.isEmpty())name="NFC-A";if(name.length()>48)throw new IllegalArgumentException("name");
        return new CardModel(name,hex(uid,4,7,10),hex(sak,1),hex(atqa,2));
    }
    private static String hex(String text,int... widths){
        String normalized=text.replaceAll("[\\s:.-]","").toUpperCase(Locale.ROOT);
        if(!normalized.matches("[0-9A-F]+"))throw new IllegalArgumentException("hex");
        for(int n:widths)if(normalized.length()==n*2)return normalized;
        throw new IllegalArgumentException("length");
    }
    static JSONObject json(CardModel card)throws JSONException{
        return new JSONObject().put("type","NFC_A").put("name",card.getName()).put("uid",card.getUid()).put("sak",card.getSak()).put("atqa",card.getAtqa());
    }
    static CardModel read(JSONObject j)throws JSONException{
        if(j.has("type")&&!"NFC_A".equals(j.getString("type")))throw new IllegalArgumentException("card type");
        return checked(j.optString("name"),j.getString("uid"),j.getString("sak"),j.getString("atqa"));
    }
    static CardModel read(InputStream input)throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int n;
        while((n=input.read(buffer))!=-1){if(out.size()+n>4096)throw new IOException("profile size");out.write(buffer,0,n);}
        return read(new JSONObject(out.toString(StandardCharsets.UTF_8.name())));
    }
    static CardModel select(Context context,CardModel card)throws Exception{
        CardModel valid=checked(card.getName(),card.getUid(),card.getSak(),card.getAtqa());
        File dir=new File(context.getFilesDir(),"ynfc");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("directory");
        AtomicFile atomic=new AtomicFile(new File(dir,"selected-nfc-a.json"));FileOutputStream output=null;
        try{output=atomic.startWrite();output.write(json(valid).toString().getBytes(StandardCharsets.UTF_8));output.getFD().sync();atomic.finishWrite(output);}
        catch(Exception e){if(output!=null)atomic.failWrite(output);throw e;}
        try(InputStream input=atomic.openRead()){return read(input);}
    }
}
