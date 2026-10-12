package com.tencent.wxcloudrun.library;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import static com.tencent.wxcloudrun.library.Rules.*;

@Configuration
public class ApiAccess implements WebMvcConfigurer {
  private final LibraryService service;
  private final Map<String,Bucket> buckets=new ConcurrentHashMap<>();
  private final boolean testProfile;
  private record Bucket(long minute,AtomicInteger count){}
  public ApiAccess(LibraryService service,Environment env){this.service=service;this.testProfile=Arrays.asList(env.getActiveProfiles()).contains("test");}
  private void limit(String key,int max){
    if(testProfile)return;
    long minute=System.currentTimeMillis()/60000;
    if(buckets.size()>10000)buckets.entrySet().removeIf(e->e.getValue().minute()!=minute);
    Bucket b=buckets.compute(key,(k,old)->old==null||old.minute()!=minute?new Bucket(minute,new AtomicInteger()):old);
    require(b.count().incrementAndGet()<=max,429,"操作太频繁，请稍后再试");
  }
  @Override public void addInterceptors(InterceptorRegistry registry){registry.addInterceptor(new HandlerInterceptor(){
    public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler){
      res.setHeader("X-Content-Type-Options","nosniff");res.setHeader("Cache-Control","no-store");
      String path=req.getRequestURI();
      require(req.getContentLengthLong()<=32768,413,"请求内容过大");
      if(Set.of("/api/health","/api/config").contains(path))return true;
      if(path.equals("/api/auth/dev")||path.equals("/api/auth/wechat")){limit("auth:"+req.getRemoteAddr(),15);return true;}
      var u=service.authenticate(req.getHeader("Authorization"));req.setAttribute("libraryUser",u);String identity=u.id()==0?u.pendingTokenHash():String.valueOf(u.id());limit("user:"+identity,240);
      if(path.equals("/api/me/class")||path.equals("/api/me/class/create")||path.equals("/api/me/join")||path.equals("/api/me/teacher"))limit("join:"+identity,10);
      if(path.startsWith("/api/books/lookup/"))limit("isbn:"+u.id(),20);
      return true;
    }
  }).addPathPatterns("/api/**");}
}
