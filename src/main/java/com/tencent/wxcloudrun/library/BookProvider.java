package com.tencent.wxcloudrun.library;

import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static com.tencent.wxcloudrun.library.Rules.*;

@Service
public class BookProvider {
  private final LibrarySettings settings;
  private final LibraryStore db;
  private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NEVER).build();
  public BookProvider(LibrarySettings settings,LibraryStore db){this.settings=settings;this.db=db;}
  private String encode(String value){return URLEncoder.encode(value,StandardCharsets.UTF_8);}
  private byte[] get(String url,int max) throws Exception {
    var response=client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build(),HttpResponse.BodyHandlers.ofInputStream());
    try(var body=response.body()){require(response.statusCode()==200,502,"上游服务暂时不可用");byte[] bytes=body.readNBytes(max+1);require(bytes.length<=max,502,"上游响应过大");return bytes;}
  }
  public String openid(String code){
    require(!settings.appSecret.isBlank(),503,"请先在后台服务器配置 WECHAT_APP_SECRET");
    try{
      var body=db.object(new String(get("https://api.weixin.qq.com/sns/jscode2session?appid="+encode(settings.appId)+"&secret="+encode(settings.appSecret)+"&js_code="+encode(code)+"&grant_type=authorization_code",65536),StandardCharsets.UTF_8));
      require(body.get("openid") instanceof String&&(!body.containsKey("errcode")||Objects.equals(body.get("errcode"),0)),401,"微信登录凭证已失效，请重试");
      return text(body.get("openid"),"微信身份",128,true);
    }catch(Problem e){throw e;}catch(Exception e){throw new Problem(502,"微信登录服务暂时不可用，请重试");}
  }
  @SuppressWarnings("unchecked")
  public synchronized Map<String,Object> lookup(String isbn){
    var cached=db.one("SELECT data_json FROM isbn_cache WHERE isbn=? AND expires_at>?",isbn,time());
    if(cached!=null)return db.object((String)cached.get("data_json"));
    if(settings.tanshuKey.isBlank())return missing(isbn,"后台尚未配置探数接口，可手动添加书籍");
    try{
      var body=db.object(new String(get("https://api.tanshuapi.com/api/isbn/v2/index?key="+encode(settings.tanshuKey)+"&isbn="+isbn,1024*1024),StandardCharsets.UTF_8));
      if(!Objects.equals(body.get("code"),1)||!(body.get("data") instanceof Map))return missing(isbn,"探数接口未返回图书信息，请核对 ISBN 或账户额度");
      Map<String,Object> data=(Map<String,Object>)body.get("data");
      if(!(data.get("title") instanceof String)||((String)data.get("title")).isBlank())return missing(isbn,"未查询到图书信息");
      if(data.get("isbn")!=null)require(isbn(data.get("isbn")).equals(isbn),502,"返回的 ISBN 不匹配");
      Map<String,Object> result=new LinkedHashMap<>();result.put("isbn",isbn);result.put("title",text(data.get("title"),"书名",200,true));result.put("author",text(data.get("author"),"作者",300,false));result.put("publisher",text(data.get("publisher"),"出版社",200,false));result.put("source","tanshu");result.put("cover_url","");
      try{result.put("cover_url",saveCover((String)data.get("img")));}catch(Exception e){result.put("warning","书目信息已获取，但封面保存失败；可手动填写永久 HTTPS 封面地址");}
      Map<String,Object> metadata=new LinkedHashMap<>();
      for(String field:List.of("pubdate","pubplace","ciptxt","pages","price","binding","keyword","edition","impression","language","format","class","summary")){
        String value=Objects.toString(data.get(field),"");int max=Set.of("summary","ciptxt").contains(field)?10000:300;metadata.put(field,value.substring(0,Math.min(value.length(),max)));
      }
      result.put("metadata",metadata);
      if(!result.containsKey("warning"))db.write(()->{
        String expires=time(Instant.now().plus(1,ChronoUnit.DAYS));
        if(db.update("UPDATE isbn_cache SET data_json=?,expires_at=? WHERE isbn=?",db.json(result),expires,isbn)==0)db.update("INSERT INTO isbn_cache(isbn,data_json,expires_at) VALUES(?,?,?)",isbn,db.json(result),expires);
        return null;
      });
      return result;
    }catch(Exception e){return missing(isbn,"探数接口暂时不可用，请重试或手动添加书籍");}
  }
  private Map<String,Object> missing(String isbn,String warning){return new LinkedHashMap<>(Map.of("isbn",isbn,"found",false,"warning",warning));}
  private String saveCover(String address) throws Exception {
    if(address==null||address.isBlank())return "";
    var uri=URI.create(address);require("static.tanshuapi.com".equals(uri.getHost())&&uri.getUserInfo()==null&&uri.getPort()==-1&&Set.of("http","https").contains(uri.getScheme()),502,"封面来源不受支持");
    byte[] image=get(address.replaceFirst("^http:","https:"),5*1024*1024);
    String ext=image.length>=3&&(image[0]&255)==255&&(image[1]&255)==216&&(image[2]&255)==255?"jpg":image.length>=8&&Arrays.equals(Arrays.copyOf(image,8),new byte[]{(byte)137,80,78,71,13,10,26,10})?"png":image.length>=12&&new String(image,0,4,StandardCharsets.US_ASCII).equals("RIFF")&&new String(image,8,4,StandardCharsets.US_ASCII).equals("WEBP")?"webp":"";
    require(!ext.isEmpty(),502,"不支持的封面格式");String filename=hash(image)+"."+ext;
    db.write(()->{if(db.count("SELECT COUNT(*) FROM covers WHERE filename=?",filename)==0)db.update("INSERT INTO covers(filename,media_type,image_data,created_at) VALUES(?,?,?,?)",filename,"image/"+(ext.equals("jpg")?"jpeg":ext),image,time());return null;});
    return "/covers/"+filename;
  }
}
