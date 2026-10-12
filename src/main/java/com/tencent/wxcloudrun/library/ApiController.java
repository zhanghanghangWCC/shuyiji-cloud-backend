package com.tencent.wxcloudrun.library;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import java.time.Duration;
import java.util.Map;
import static com.tencent.wxcloudrun.library.Rules.*;

@RestController
public class ApiController {
  private final LibraryService service;
  private final LibrarySettings settings;
  private final LibraryStore db;
  private final BookProvider provider;
  public ApiController(LibraryService s,LibrarySettings c,LibraryStore d,BookProvider p){service=s;settings=c;db=d;provider=p;}
  private LibraryService.User user(HttpServletRequest request){return (LibraryService.User)request.getAttribute("libraryUser");}
  private Object write(HttpServletRequest req,Map<String,Object>b,java.util.function.Supplier<Object> action){return service.mutate(user(req),req.getHeader("Idempotency-Key"),req.getRequestURI(),b,action);}
  @GetMapping("/api/health") Object health(){db.count("SELECT COUNT(*) FROM mutation_lock");return Map.of("ok",true,"service","shuyiji-springboot");}
  @GetMapping("/api/config") Object config(){return Map.of("devAuth",settings.devAuth,"loanDays",settings.loanDays,"teacherOnly",true,"defaultRole",settings.defaultRole);}
  @PostMapping("/api/auth/wechat") Object wechat(HttpServletRequest request,@RequestBody Map<String,Object>b){
    String cloudOpenid=request.getHeader("X-WX-OPENID");
    String openid;
    if(cloudOpenid!=null&&!cloudOpenid.isBlank()){
      require(settings.appId.equals(request.getHeader("X-WX-APPID")),401,"云托管小程序身份不匹配");
      openid=text(cloudOpenid,"微信身份",128,true);
    }else{
      openid=provider.openid(text(b.get("code"),"微信登录凭证",256,true));
    }
    return service.login(openid,"");
  }
  @PostMapping("/api/auth/dev") Object demo(@RequestBody Map<String,Object>b){
    require(settings.devAuth&&settings.local,404,"接口不存在");String account=text(b.get("account"),"演示账号",20,true);
    var names=Map.of("teacher","演示老师","student","演示学生","student2","演示学生二");require(names.containsKey(account),400,"请选择演示身份");return service.login("dev:"+account,names.get(account));
  }
  @GetMapping("/api/me") Object me(HttpServletRequest r){return service.me(user(r));}
  @PostMapping("/api/logout") Object logout(HttpServletRequest r){service.logout(r.getHeader("Authorization"));return Map.of("ok",true);}
  @GetMapping("/api/classes") Object classes(){return service.classes();}
  @PostMapping("/api/me/class") Object join(HttpServletRequest r,@RequestBody Map<String,Object>b){return service.join(user(r),b);}
  @PostMapping("/api/me/class/create") @ResponseStatus(HttpStatus.CREATED) Object createAndJoinClass(HttpServletRequest r,@RequestBody Map<String,Object>b){return service.createAndJoinClass(user(r),b);}
  @PostMapping("/api/me/join") Object joinByInvite(HttpServletRequest r,@RequestBody Map<String,Object>b){return service.joinByInvite(user(r),b);}
  @PostMapping("/api/me/teacher") Object applyTeacher(HttpServletRequest r,@RequestBody Map<String,Object>b){return service.applyTeacher(user(r),b);}
  @PostMapping("/api/me/claim") Object claim(HttpServletRequest r,@RequestBody Map<String,Object>b){return service.claim(user(r),b);}
  @PostMapping("/api/classes") @ResponseStatus(HttpStatus.CREATED) Object createClass(HttpServletRequest r,@RequestBody Map<String,Object>b){return write(r,b,()->service.createClass(b));}
  @GetMapping("/api/classes/invite") Object currentInvite(HttpServletRequest r){return service.currentInvite(user(r));}
  @PostMapping("/api/classes/invite") Object invite(HttpServletRequest r,@RequestBody Map<String,Object>b){return write(r,b,()->service.invite(user(r)));}
  @GetMapping("/api/members") Object members(HttpServletRequest r){return service.members(user(r));}
  @GetMapping("/api/stats") Object stats(HttpServletRequest r){return service.stats(user(r));}
  @GetMapping("/api/books") Object books(HttpServletRequest r,@RequestParam(defaultValue="")String q,@RequestParam(defaultValue="1")int page){return service.books(user(r),q,page);}
  @GetMapping("/api/books/lookup/{isbn}") Object lookup(HttpServletRequest r,@PathVariable String isbn){return service.lookup(user(r),isbn);}
  @GetMapping("/api/books/{isbn}") Object book(HttpServletRequest r,@PathVariable String isbn){return service.book(user(r),isbn);}
  @PostMapping("/api/inventory") @ResponseStatus(HttpStatus.CREATED) Object intake(HttpServletRequest r,@RequestBody Map<String,Object>b){return write(r,b,()->service.intake(user(r),b));}
  @PostMapping("/api/loans") @ResponseStatus(HttpStatus.CREATED) Object borrow(HttpServletRequest r,@RequestBody Map<String,Object>b){return write(r,b,()->service.borrow(user(r),b));}
  @GetMapping("/api/loans") Object loans(HttpServletRequest r,@RequestParam(defaultValue="")String status,@RequestParam(required=false)String isbn,@RequestParam(defaultValue="false")boolean mine,@RequestParam(defaultValue="1")int page){return service.loans(user(r),status,isbn,mine,page);}
  @PostMapping("/api/loans/{id}/return") Object giveBack(HttpServletRequest r,@PathVariable long id,@RequestBody Map<String,Object>b){require(id>0,400,"借阅编号不正确");return write(r,b,()->service.giveBack(user(r),id,b));}
  @GetMapping("/api/events") Object events(HttpServletRequest r,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="10")int limit,@RequestParam(required=false)String action){return service.events(user(r),page,limit,action);}
  @GetMapping("/covers/{filename}") ResponseEntity<byte[]> cover(@PathVariable String filename){
    require(filename.matches("[a-f0-9]{64}\\.(jpg|png|webp)"),404,"封面不存在");
    var rows=db.jdbc.query("SELECT media_type,image_data FROM covers WHERE filename=?",(rs,n)->ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic().immutable()).contentType(MediaType.parseMediaType(rs.getString(1))).body(rs.getBytes(2)),filename);
    require(!rows.isEmpty(),404,"封面不存在");return rows.get(0);
  }
  @GetMapping("/api/covers/{filename}") Object coverData(@PathVariable String filename){
    require(filename.matches("[a-f0-9]{64}\\.(jpg|png|webp)"),404,"封面不存在");
    var row=db.one("SELECT media_type,image_data FROM covers WHERE filename=?",filename);
    require(row!=null,404,"封面不存在");
    return Map.of("mediaType",row.get("media_type"),"base64",java.util.Base64.getEncoder().encodeToString((byte[])row.get("image_data")));
  }
}

@RestControllerAdvice
class ApiErrors {
  @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class) ResponseEntity<?> notFound(Exception e){return ResponseEntity.status(404).body(Map.of("error","页面或资源不存在"));}
  @ExceptionHandler(Rules.Problem.class) ResponseEntity<?> problem(Rules.Problem e){return ResponseEntity.status(e.status).body(Map.of("error",e.getMessage()));}
  @ExceptionHandler({HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class}) ResponseEntity<?> invalid(Exception e){return ResponseEntity.badRequest().body(Map.of("error","请求参数或 JSON 格式不正确"));}
  @ExceptionHandler(DataIntegrityViolationException.class) ResponseEntity<?> conflict(Exception e){return ResponseEntity.status(409).body(Map.of("error","数据已变更或操作冲突，请刷新后重试"));}
  @ExceptionHandler(Exception.class) ResponseEntity<?> unexpected(Exception e){return ResponseEntity.status(500).body(Map.of("error","服务器暂时无法处理，请稍后重试"));}
}
