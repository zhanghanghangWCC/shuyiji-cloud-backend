package com.tencent.wxcloudrun.library;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;

public final class Rules {
  private Rules() {}
  public static class Problem extends RuntimeException {
    public final int status;
    public Problem(int status,String message){super(message);this.status=status;}
  }
  public static void require(boolean condition,int status,String message){if(!condition)throw new Problem(status,message);}
  public static String text(Object value,String label,int max,boolean required){
    require(value==null&&!required || value instanceof String,400,label+"格式不正确");
    String s=value==null?"":((String)value).trim();
    require((!required||!s.isEmpty())&&s.length()<=max,400,label+"长度不正确");return s;
  }
  public static int integer(Object value,String label,int max){
    require(value instanceof Number,400,label+"必须为整数");
    Number n=(Number)value;require(n.doubleValue()==n.longValue()&&n.longValue()>0&&n.longValue()<=max,400,label+"必须为 1–"+max+" 的整数");return n.intValue();
  }
  public static long id(Object value){return integer(value,"编号",Integer.MAX_VALUE);}
  public static String isbn(Object value){
    String s=text(value,"ISBN",40,true).replaceAll("[\\s-]","").toUpperCase();
    if(s.matches("\\d{9}[\\dX]")){
      int sum=0;for(int i=0;i<10;i++)sum+=(s.charAt(i)=='X'?10:s.charAt(i)-'0')*(10-i);
      require(sum%11==0,400,"ISBN 校验码不正确");s="978"+s.substring(0,9);sum=0;
      for(int i=0;i<12;i++)sum+=(s.charAt(i)-'0')*(i%2==0?1:3);s+=(10-sum%10)%10;
    }
    require(s.matches("(978|979)\\d{10}"),400,"请扫描图书的 ISBN 条形码（978/979 开头）");
    int sum=0;for(int i=0;i<13;i++)sum+=(s.charAt(i)-'0')*(i%2==0?1:3);
    require(sum%10==0,400,"ISBN 校验码不正确");return s;
  }
  public static String cover(Object value){
    String s=text(value,"封面地址",2000,false);
    if(s.isEmpty()||s.matches("/covers/[a-f0-9]{64}\\.(jpg|png|webp)"))return s;
    try{var u=java.net.URI.create(s);require("https".equals(u.getScheme())&&u.getHost()!=null&&u.getUserInfo()==null,400,"封面需为 HTTPS 地址");}
    catch(IllegalArgumentException e){throw new Problem(400,"封面地址不正确");}return s;
  }
  public static String hash(String value){return hash(value.getBytes(StandardCharsets.UTF_8));}
  public static String hash(byte[] value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));}catch(Exception e){throw new IllegalStateException(e);}}
  public static String token(){byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);return HexFormat.of().formatHex(bytes);}
  public static String sixDigitCode(){return String.format("%06d",new SecureRandom().nextInt(1000000));}
  public static String time(){return time(Instant.now());}
  public static String time(Instant instant){return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC).format(instant);}
  public static long number(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
}
