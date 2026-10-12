package com.tencent.wxcloudrun.library;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class LibrarySettings {
  public final boolean devAuth,local;
  public final String appId,appSecret,tanshuKey,defaultRole;
  public final int sessionDays,loanDays;
  private final Set<String> admins;
  public LibrarySettings(Environment env){
    local=Arrays.asList(env.getActiveProfiles()).contains("local")||Arrays.asList(env.getActiveProfiles()).contains("test");
    devAuth=env.getProperty("library.dev-auth",Boolean.class,false);
    Rules.require(local||!devAuth,500,"生产环境禁止开发登录");
    appId=env.getProperty("library.app-id","");appSecret=env.getProperty("library.app-secret","");tanshuKey=env.getProperty("library.tanshu-key","");
    sessionDays=env.getProperty("library.session-days",Integer.class,7);loanDays=env.getProperty("library.loan-days",Integer.class,30);
    Rules.require(sessionDays>0&&sessionDays<=30&&loanDays>0&&loanDays<=365,500,"借期或会话天数配置错误");
    admins=Arrays.stream(env.getProperty("library.admin-openids","").split(",")).map(String::trim).filter(s->!s.isEmpty()).collect(Collectors.toSet());
    String configuredRole=env.getProperty("library.default-role","student");
    Rules.require(Set.of("teacher","student").contains(configuredRole),500,"默认登录身份配置错误");
    defaultRole="student";
  }
  public String role(String openid){
    if(admins.contains(openid))return "teacher";
    if(devAuth&&openid.startsWith("dev:"))return openid.equals("dev:teacher")?"teacher":"student";
    return defaultRole;
  }
}
