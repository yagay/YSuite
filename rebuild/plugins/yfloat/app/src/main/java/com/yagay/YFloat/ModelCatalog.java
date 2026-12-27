package com.yagay.YFloat;

import org.json.*;
import java.util.*;

/** Original OcrModelManager's four PP-OCR variants. Transfer is performed by Suite, not the plugin. */
final class ModelCatalog {
    record Spec(String key,String title,String det,String rec,long detMin,long recMin,long detMax,long recMax){}
    static final List<Spec> MODELS=List.of(
        new Spec("tiny","PP-OCRv6 Tiny","PP-OCRv6_tiny_det_onnx","PP-OCRv6_tiny_rec_onnx",1500000,4000000,8000000,16000000),
        new Spec("small","PP-OCRv6 Small","PP-OCRv6_small_det_onnx","PP-OCRv6_small_rec_onnx",9000000,20000000,24000000,50000000),
        new Spec("medium","PP-OCRv6 Medium","PP-OCRv6_medium_det_onnx","PP-OCRv6_medium_rec_onnx",60000000,74000000,100000000,125000000),
        new Spec("mobile","PP-OCRv5 Mobile","PP-OCRv5_mobile_det_onnx","PP-OCRv5_mobile_rec_onnx",4000000,14000000,14000000,35000000));
    static Spec find(String key){for(Spec s:MODELS)if(s.key.equals(key))return s;throw new IllegalArgumentException("model");}
    private static JSONObject file(String slot,String project,String name,long min,long max)throws JSONException{
        return new JSONObject().put("slot",slot).put("url","https://huggingface.co/PaddlePaddle/"+project+"/resolve/main/"+name+"?download=true").put("min",min).put("max",max);
    }
    static String request(String key)throws JSONException{
        Spec s=find(key);
        return new JSONObject().put("domains",new JSONArray(List.of("huggingface.co","hf.co")))
            .put("items",new JSONArray().put(file("det",s.det,"inference.onnx",s.detMin,s.detMax))
                .put(file("rec",s.rec,"inference.onnx",s.recMin,s.recMax))
                .put(file("config",s.rec,"inference.yml",4000,8*1024*1024))).toString();
    }
}
