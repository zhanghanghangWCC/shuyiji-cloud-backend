package com.tencent.wxcloudrun.library;

import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import static com.tencent.wxcloudrun.library.Rules.*;

@Service
public class LibraryService {
  public record User(long id,String openid,String name,Long classId,String role,String pendingTokenHash){}
  private final LibraryStore db;
  private final LibrarySettings settings;
  private final BookProvider provider;
  private static final String STOCK="SELECT b.*,i.total,i.available,i.total-i.available AS borrowed FROM inventory i JOIN books b ON b.isbn=i.isbn";
  public LibraryService(LibraryStore db,LibrarySettings settings,BookProvider provider){this.db=db;this.settings=settings;this.provider=provider;}
  @PostConstruct void initialize(){db.write(()->{
    require(settings.local||db.count("SELECT COUNT(*) FROM users WHERE openid LIKE 'dev:%'")==0,500,"生产环境禁止使用含演示账号的数据库");
    if(settings.devAuth&&db.count("SELECT COUNT(*) FROM classes")==0)db.insert("INSERT INTO classes(name,invite_hash,invite_code,created_at) VALUES(?,?,?,?)","演示学校 · 三年级一班",hash("123456"),"123456",time());
    if(settings.devAuth){db.update("UPDATE classes SET invite_hash=?,invite_code=? WHERE name=? AND invite_hash=?",hash("123456"),"123456","演示学校 · 三年级一班",hash("DEMO2026"));db.update("UPDATE classes SET invite_code=? WHERE name=? AND invite_hash=? AND invite_code IS NULL","123456","演示学校 · 三年级一班",hash("123456"));}return null;
  });}
  User user(long id){var u=db.one("SELECT u.*,p.role AS platform_role FROM users u LEFT JOIN platform_roles p ON p.user_id=u.id WHERE u.id=?",id);require(u!=null,401,"账号不存在");String role=(String)u.get("platform_role");return new User(id,(String)u.get("openid"),(String)u.get("name"),u.get("class_id")==null?null:number(u,"class_id"),role==null?settings.role((String)u.get("openid")):role,null);}
  public Map<String,Object> me(User u){if(u.id()==0){var pending=new LinkedHashMap<String,Object>();pending.put("id",null);pending.put("name",u.name());pending.put("class_id",null);pending.put("class_name",null);pending.put("role",u.role());return pending;}var result=db.one("SELECT u.id,u.name,u.class_id,c.name AS class_name FROM users u LEFT JOIN classes c ON c.id=u.class_id WHERE u.id=?",u.id());result.put("role",user(u.id()).role());return result;}
  public User authenticate(String bearer){
    require(bearer!=null&&bearer.matches("Bearer [a-f0-9]{64}"),401,"请先登录");
    String tokenHash=hash(bearer.substring(7));var session=db.one("SELECT user_id FROM sessions WHERE token_hash=? AND expires_at>?",tokenHash,time());if(session!=null)return user(number(session,"user_id"));
    var pending=db.one("SELECT openid,name,role FROM pending_sessions WHERE token_hash=? AND expires_at>?",tokenHash,time());require(pending!=null,401,"登录已过期，请重新登录");return new User(0,(String)pending.get("openid"),(String)pending.get("name"),null,(String)pending.get("role"),tokenHash);
  }
  public Map<String,Object> login(String openid,String name){return db.write(()->{
    var row=db.one("SELECT id FROM users WHERE openid=?",openid);
    db.update("DELETE FROM sessions WHERE expires_at<?",time());db.update("DELETE FROM pending_sessions WHERE expires_at<?",time());String token=token(),expires=time(Instant.now().plus(settings.sessionDays,ChronoUnit.DAYS)),tokenHash=hash(token);
    if(row!=null){long id=number(row,"id");db.update("INSERT INTO sessions(token_hash,user_id,expires_at) VALUES(?,?,?)",tokenHash,id,expires);return Map.of("token",token,"expires_at",expires,"user",me(user(id)));}
    String role=settings.role(openid);db.update("INSERT INTO pending_sessions(token_hash,openid,name,role,expires_at) VALUES(?,?,?,?,?)",tokenHash,openid,name,role,expires);
    return Map.of("token",token,"expires_at",expires,"user",me(new User(0,openid,name,null,role,tokenHash)));
  });}
  public void logout(String bearer){String tokenHash=hash(bearer.substring(7));db.update("DELETE FROM sessions WHERE token_hash=?",tokenHash);db.update("DELETE FROM pending_sessions WHERE token_hash=?",tokenHash);}
  public Object applyTeacher(User u,Map<String,Object>b){return db.write(()->{
    String name=text(b.get("name"),"姓名",40,true);boolean alreadyTeacher=u.id()==0&&"teacher".equals(u.role());
    if(!alreadyTeacher){String code=text(b.get("teacher_code"),"教师申请码",6,true);require(code.matches("\\d{6}"),400,"请输入 6 位数字教师申请码");var saved=db.one("SELECT code_hash FROM teacher_codes WHERE id=1");require(saved!=null&&hash(code).equals(saved.get("code_hash")),403,"教师申请码不正确，请向平台管理员获取");}
    if(u.id()==0){db.update("UPDATE pending_sessions SET name=?,role='teacher' WHERE token_hash=?",name,u.pendingTokenHash());return me(new User(0,u.openid(),name,null,"teacher",u.pendingTokenHash()));}
    if(db.count("SELECT COUNT(*) FROM platform_roles WHERE user_id=?",u.id())==0)db.update("INSERT INTO platform_roles(user_id,role) VALUES(?,'teacher')",u.id());
    else db.update("UPDATE platform_roles SET role='teacher' WHERE user_id=?",u.id());
    db.update("UPDATE users SET name=? WHERE id=?",name,u.id());return me(user(u.id()));
  });}
  public Object joinByInvite(User u,Map<String,Object>b){return db.write(()->{
    String code=text(b.get("invite_code"),"班级邀请码",6,true),name=text(b.get("name"),"姓名",40,true);
    require(code.matches("\\d{6}"),400,"请输入 6 位数字班级邀请码");
    var cls=db.one("SELECT id FROM classes WHERE invite_hash=?",hash(code));require(cls!=null,403,"班级邀请码不正确，请向老师获取");
    long classId=number(cls,"id");User current=u.id()==0?u:user(u.id());
    if(current.classId()!=null&&current.classId()!=classId)require(db.count("SELECT COUNT(*) FROM loans WHERE user_id=? AND returned_quantity<quantity",u.id())==0,409,"还有未归还图书，暂时不能更换班级");
    return me(user(materialize(u,classId,name)));
  });}
  private long materialize(User u,long classId,String name){
    if(u.id()!=0){db.update("UPDATE users SET name=?,class_id=? WHERE id=?",name,classId,u.id());persistTeacherRole(u,u.id());return u.id();}
    var pending=db.one("SELECT expires_at FROM pending_sessions WHERE token_hash=? AND expires_at>?",u.pendingTokenHash(),time());require(pending!=null,401,"登录已过期，请重新登录");
    var existing=db.one("SELECT id FROM users WHERE openid=?",u.openid());long userId;
    if(existing==null){userId=db.insert("INSERT INTO users(openid,name,class_id,created_at) VALUES(?,?,?,?)",u.openid(),name,classId,time());}
    else{userId=number(existing,"id");db.update("UPDATE users SET name=?,class_id=? WHERE id=? AND class_id IS NULL",name,classId,userId);}
    persistTeacherRole(u,userId);
    db.update("INSERT INTO sessions(token_hash,user_id,expires_at) VALUES(?,?,?)",u.pendingTokenHash(),userId,pending.get("expires_at"));db.update("DELETE FROM pending_sessions WHERE token_hash=?",u.pendingTokenHash());return userId;
  }
  private void persistTeacherRole(User u,long userId){
    if("teacher".equals(u.role()))db.update("INSERT INTO platform_roles(user_id,role) VALUES(?,'teacher') ON DUPLICATE KEY UPDATE role='teacher'",userId);
  }
  public Map<String,Object> claim(User u,Map<String,Object>b){return db.write(()->{
    String code=text(b.get("binding_code"),"绑定码",32,true).toUpperCase();
    var target=db.one("SELECT pb.user_id FROM platform_bindings pb JOIN users target ON target.id=pb.user_id WHERE pb.code_hash=? AND pb.expires_at>? AND target.openid LIKE 'platform:%'",hash(code),time());
    require(target!=null,403,"绑定码无效或已过期，请联系管理员重新生成");
    long targetId=number(target,"user_id");require(targetId!=u.id(),409,"账号已绑定");
    if(u.id()==0){var pending=db.one("SELECT expires_at FROM pending_sessions WHERE token_hash=? AND expires_at>?",u.pendingTokenHash(),time());require(pending!=null,401,"登录已过期，请重新登录");db.update("UPDATE users SET openid=? WHERE id=?",u.openid(),targetId);db.update("INSERT INTO sessions(token_hash,user_id,expires_at) VALUES(?,?,?)",u.pendingTokenHash(),targetId,pending.get("expires_at"));db.update("DELETE FROM pending_sessions WHERE token_hash=?",u.pendingTokenHash());db.update("DELETE FROM platform_bindings WHERE user_id=?",targetId);return me(user(targetId));}
    require(u.classId()==null&&db.count("SELECT COUNT(*) FROM loans WHERE user_id=? OR operator_id=?",u.id(),u.id())==0&&db.count("SELECT COUNT(*) FROM events WHERE operator_id=?",u.id())==0,409,"当前账号已有班级或借阅记录，不能直接绑定");
    db.update("UPDATE sessions SET user_id=? WHERE user_id=?",targetId,u.id());
    db.update("DELETE FROM operations WHERE user_id=?",u.id());
    db.update("DELETE FROM users WHERE id=?",u.id());
    db.update("UPDATE users SET openid=? WHERE id=?",u.openid(),targetId);
    db.update("DELETE FROM platform_bindings WHERE user_id=?",targetId);
    return me(user(targetId));
  });}
  public void teacher(User u){require("teacher".equals(u.id()==0?u.role():user(u.id()).role()),403,"仅老师可以操作");}
  public void inClass(User u){require(u.classId()!=null,409,"请先选择并加入班级");}
  public List<Map<String,Object>> classes(){return db.all("SELECT id,name FROM classes ORDER BY name");}
  public Map<String,Object> join(User u,Map<String,Object>b){return db.write(()->{
    long classId=id(b.get("class_id"));String name=text(b.get("name"),"姓名",40,true),code=text(b.get("invite_code"),"邀请码",32,false).toUpperCase();
    var cls=db.one("SELECT * FROM classes WHERE id=?",classId);require(cls!=null,404,"班级不存在");
    require((u.id()==0?u.role():user(u.id()).role()).equals("teacher")||(u.classId()!=null&&classId==u.classId())||(!code.isEmpty()&&hash(code).equals(cls.get("invite_hash"))),403,"班级邀请码不正确，请向老师获取");
    User current=u.id()==0?u:user(u.id());
    if(current.classId()!=null&&current.classId()!=classId)require(db.count("SELECT COUNT(*) FROM loans WHERE user_id=? AND returned_quantity<quantity",u.id())==0,409,"还有未归还图书，暂时不能更换班级");
    return me(user(materialize(u,classId,name)));
  });}
  public Object mutate(User u,String key,String path,Map<String,Object> body,Supplier<Object> action){
    teacher(u);require(u.id()!=0,409,"请先加入班级");String requestKey=text(key,"请求流水号",100,true);require(requestKey.matches("[a-zA-Z0-9_-]{8,100}"),400,"请求流水号格式不正确");
    String fingerprint=hash(db.json(Arrays.asList(u.classId(),path,body)));
    return db.write(()->{
      require(Objects.equals(user(u.id()).classId(),u.classId()),409,"班级已变更，请刷新后重试");
      var old=db.one("SELECT * FROM operations WHERE user_id=? AND request_key=?",u.id(),requestKey);
      if(old!=null){require(fingerprint.equals(old.get("fingerprint")),409,"请求流水号已用于其他操作");return db.object((String)old.get("response_json"));}
      Object result=action.get();db.update("INSERT INTO operations(user_id,request_key,fingerprint,response_json) VALUES(?,?,?,?)",u.id(),requestKey,fingerprint,db.json(result));return result;
    });
  }
  public Object createClass(Map<String,Object>b){
    String name=text(b.get("name"),"班级名称",80,true);require(db.count("SELECT COUNT(*) FROM classes WHERE name=?",name)==0,409,"班级名称已存在");
    String code=newInviteCode();long id=db.insert("INSERT INTO classes(name,invite_hash,invite_code,created_at) VALUES(?,?,?,?)",name,hash(code),code,time());return Map.of("id",id,"name",name,"invite_code",code);
  }
  public Object createAndJoinClass(User u,Map<String,Object>b){return db.write(()->{
    teacher(u);require(u.id()==0,409,"请使用班级管理创建班级");String name=text(b.get("name"),"班级名称",80,true),userName=text(b.get("user_name"),"姓名",40,true);
    require(db.count("SELECT COUNT(*) FROM users WHERE openid=?",u.openid())==0,409,"账号已加入班级，请刷新后重试");require(db.count("SELECT COUNT(*) FROM classes WHERE name=?",name)==0,409,"班级名称已存在");String code=newInviteCode();long classId=db.insert("INSERT INTO classes(name,invite_hash,invite_code,created_at) VALUES(?,?,?,?)",name,hash(code),code,time());
    long userId=materialize(u,classId,userName);return Map.of("id",classId,"name",name,"invite_code",code,"user",me(user(userId)));
  });}
  private String newInviteCode(){String code;do{code=sixDigitCode();}while(db.count("SELECT COUNT(*) FROM classes WHERE invite_hash=?",hash(code))>0);return code;}
  public Object currentInvite(User u){teacher(u);inClass(u);var cls=db.one("SELECT invite_code FROM classes WHERE id=?",u.classId());require(cls!=null,404,"班级不存在");return cls;}
  public Object invite(User u){teacher(u);inClass(u);String code=newInviteCode();db.update("UPDATE classes SET invite_hash=?,invite_code=? WHERE id=?",hash(code),code,u.classId());return Map.of("invite_code",code);}
  public List<Map<String,Object>> members(User u){teacher(u);inClass(u);var list=db.all("SELECT u.id,u.name,u.openid,p.role AS platform_role FROM users u LEFT JOIN platform_roles p ON p.user_id=u.id WHERE u.class_id=? ORDER BY u.name,u.id",u.classId());for(var row:list){String role=(String)row.remove("platform_role");row.put("role",role==null?settings.role((String)row.get("openid")):role);row.remove("openid");}return list;}
  public Map<String,Object> stats(User u){inClass(u);var row=db.one("SELECT COUNT(*) AS titles,COALESCE(SUM(total),0) AS total,COALESCE(SUM(available),0) AS available,COALESCE(SUM(total-available),0) AS borrowed FROM inventory WHERE class_id=?",u.classId());row.put("my_borrowed",db.count("SELECT COALESCE(SUM(quantity-returned_quantity),0) FROM loans WHERE user_id=? AND class_id=?",u.id(),u.classId()));return row;}
  public Map<String,Object> stock(User u,String isbn){inClass(u);return db.one(STOCK+" WHERE i.class_id=? AND i.isbn=?",u.classId(),isbn);}
  public Map<String,Object> book(User u,String raw){var b=stock(u,isbn(raw));require(b!=null,404,"本班尚未录入这本书，请先办理入库");return b;}
  private int offset(int page){integer(page,"页码",100000);return (page-1)*30;}
  public Object books(User u,String query,int page){
    inClass(u);int offset=offset(page);String q="%"+text(query,"搜索内容",100,false).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
    String where=" WHERE i.class_id=? AND (b.title LIKE ? ESCAPE '!' OR b.author LIKE ? ESCAPE '!' OR b.isbn LIKE ? ESCAPE '!')";
    return Map.of("items",db.all(STOCK+where+" ORDER BY b.updated_at DESC,b.isbn LIMIT 30 OFFSET ?",u.classId(),q,q,q,offset),"total",db.count("SELECT COUNT(*) FROM inventory i JOIN books b ON b.isbn=i.isbn"+where,u.classId(),q,q,q),"page",page);
  }
  public Map<String,Object> lookup(User u,String raw){
    teacher(u);inClass(u);String isbn=isbn(raw);var book=db.one("SELECT * FROM books WHERE isbn=?",isbn);boolean local=book!=null;
    if(local)book.put("metadata",db.object((String)book.get("metadata_json")));else book=provider.lookup(isbn);
    book.put("found",book.containsKey("title"));book.put("from",local?"local":"remote");book.put("inventory",stock(u,isbn));return book;
  }
  public Object intake(User u,Map<String,Object>b){
    inClass(u);String isbn=isbn(b.get("isbn"));int quantity=integer(b.get("quantity"),"数量",1000);
    if(db.count("SELECT COUNT(*) FROM books WHERE isbn=?",isbn)==0){
      var metadata=new LinkedHashMap<String,Object>();Object raw=b.get("metadata");require(raw==null||raw instanceof Map,400,"附加书目格式不正确");Map<?,?> source=raw instanceof Map?(Map<?,?>)raw:Map.of();
      for(String field:List.of("pubdate","pubplace","ciptxt","pages","price","binding","keyword","edition","impression","language","format","class","summary"))metadata.put(field,text(source.get(field),field,Set.of("summary","ciptxt").contains(field)?10000:300,false));
      db.update("INSERT INTO books(isbn,title,author,publisher,cover_url,source,metadata_json,updated_at) VALUES(?,?,?,?,?,?,?,?)",isbn,text(b.get("title"),"书名",200,true),text(b.get("author"),"作者",300,false),text(b.get("publisher"),"出版社",200,false),cover(b.get("cover_url")),"teacher-confirmed",db.json(metadata),time());
    }else if(Boolean.TRUE.equals(b.get("update_book"))){
      db.update("UPDATE books SET title=?,author=?,publisher=?,cover_url=?,source=?,updated_at=? WHERE isbn=?",text(b.get("title"),"书名",200,true),text(b.get("author"),"作者",300,false),text(b.get("publisher"),"出版社",200,false),cover(b.get("cover_url")),"teacher-confirmed",time(),isbn);
    }
    var current=stock(u,isbn);
    if(current==null)db.update("INSERT INTO inventory(class_id,isbn,total,available) VALUES(?,?,?,?)",u.classId(),isbn,quantity,quantity);
    else {require(number(current,"total")+quantity<=1000000,400,"库存超过上限");db.update("UPDATE inventory SET total=total+?,available=available+? WHERE class_id=? AND isbn=?",quantity,quantity,u.classId(),isbn);}
    event(u,isbn,"intake",quantity,null);return stock(u,isbn);
  }
  public Object borrow(User u,Map<String,Object>b){
    inClass(u);String isbn=isbn(b.get("isbn"));int quantity=integer(b.get("quantity"),"数量",1000);long target=id(b.get("user_id"));
    require(db.count("SELECT COUNT(*) FROM users WHERE id=? AND class_id=?",target,u.classId())>0,400,"请选择本班借阅人");
    require(stock(u,isbn)!=null,404,"本班尚未录入这本书");
    require(db.update("UPDATE inventory SET available=available-? WHERE class_id=? AND isbn=? AND available>=?",quantity,u.classId(),isbn,quantity)==1,409,"可借数量不足，请刷新库存");
    long id=db.insert("INSERT INTO loans(class_id,isbn,user_id,quantity,borrowed_at,due_at,operator_id) VALUES(?,?,?,?,?,?,?)",u.classId(),isbn,target,quantity,time(),time(Instant.now().plus(settings.loanDays,ChronoUnit.DAYS)),u.id());
    event(u,isbn,"borrow",quantity,id);return Map.of("loan",db.one("SELECT * FROM loans WHERE id=?",id),"inventory",stock(u,isbn));
  }
  public Object giveBack(User u,long id,Map<String,Object>b){
    inClass(u);int quantity=integer(b.get("quantity"),"数量",1000);var loan=db.one("SELECT * FROM loans WHERE id=? AND class_id=?",id,u.classId());require(loan!=null,404,"借阅记录不存在");
    long returned=number(loan,"returned_quantity")+quantity;require(returned<=number(loan,"quantity"),409,"归还数量超过待还数量，请刷新记录");
    db.update("UPDATE loans SET returned_quantity=?,returned_at=? WHERE id=?",returned,returned==number(loan,"quantity")?time():null,id);
    String isbn=(String)loan.get("isbn");db.update("UPDATE inventory SET available=available+? WHERE class_id=? AND isbn=?",quantity,u.classId(),isbn);event(u,isbn,"return",quantity,id);
    return Map.of("loan",db.one("SELECT * FROM loans WHERE id=?",id),"inventory",stock(u,isbn));
  }
  public Object loans(User u,String status,String raw,boolean mine,int page){
    inClass(u);int offset=offset(page);String where=" WHERE l.class_id=?";var args=new ArrayList<Object>();args.add(u.classId());
    if(!u.role().equals("teacher")||mine){where+=" AND l.user_id=?";args.add(u.id());}
    if(raw!=null&&!raw.isBlank()){where+=" AND l.isbn=?";args.add(isbn(raw));}
    if("active".equals(status))where+=" AND l.returned_quantity<l.quantity";
    else if("returned".equals(status))where+=" AND l.returned_quantity=l.quantity";
    else if("overdue".equals(status)){where+=" AND l.returned_quantity<l.quantity AND l.due_at<?";args.add(time());}
    String from=" FROM loans l JOIN books b ON b.isbn=l.isbn JOIN users u ON u.id=l.user_id";
    long total=db.count("SELECT COUNT(*)"+from+where,args.toArray());args.add(offset);
    return Map.of("items",db.all("SELECT l.*,b.title,b.author,b.cover_url,u.name AS borrower,l.quantity-l.returned_quantity AS outstanding"+from+where+" ORDER BY l.id DESC LIMIT 30 OFFSET ?",args.toArray()),"total",total,"page",page);
  }
  public Object events(User u,int page,int limit,String action){teacher(u);inClass(u);integer(page,"页码",100000);integer(limit,"每页条数",30);require(action==null||action.isBlank()||List.of("intake","borrow","return").contains(action),400,"库存流水类型不正确");boolean filtered=action!=null&&!action.isBlank();String where=filtered?" WHERE e.class_id=? AND e.action=?":" WHERE e.class_id=?";Object[] args=filtered?new Object[]{u.classId(),action,limit,(page-1)*limit}:new Object[]{u.classId(),limit,(page-1)*limit};return Map.of("items",db.all("SELECT e.*,b.title,u.name AS operator FROM events e JOIN books b ON b.isbn=e.isbn JOIN users u ON u.id=e.operator_id"+where+" ORDER BY e.id DESC LIMIT ? OFFSET ?",args),"page",page,"total",filtered?db.count("SELECT COUNT(*) FROM events e"+where,u.classId(),action):db.count("SELECT COUNT(*) FROM events e"+where,u.classId()));}
  private void event(User u,String isbn,String action,int quantity,Long loan){db.update("INSERT INTO events(class_id,isbn,action,quantity,operator_id,loan_id,created_at) VALUES(?,?,?,?,?,?,?)",u.classId(),isbn,action,quantity,u.id(),loan,time());}
}
