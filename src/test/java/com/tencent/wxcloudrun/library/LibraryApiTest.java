package com.tencent.wxcloudrun.library;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.env.MockEnvironment;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:librarytest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","library.dev-auth=true"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class LibraryApiTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired LibraryStore db;
  @MockitoBean BookProvider provider;
  private static final String ISBN="9787571427719";
  private record Reply(int status,JsonNode data){}
  @BeforeEach void clean(){
    for(String table:List.of("operations","events","loans","inventory","books","sessions","pending_sessions","users","classes","isbn_cache","covers","teacher_codes"))db.update("DELETE FROM "+table);
    db.update("INSERT INTO classes(id,name,invite_hash,invite_code,created_at) VALUES(1,?,?,?,?)","演示一班",Rules.hash("123456"),"123456",Rules.time());
  }
  Reply call(String method,String path,String token,Object body,String key)throws Exception{
    var req=(method.equals("POST")?org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path):org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path)).contentType("application/json");
    if(token!=null)req.header("Authorization","Bearer "+token);
    if(key!=null)req.header("Idempotency-Key",key);
    if(body!=null)req.content(json.writeValueAsBytes(body));
    MvcResult result=mvc.perform(req).andReturn();return new Reply(result.getResponse().getStatus(),json.readTree(result.getResponse().getContentAsByteArray()));
  }
  Reply post(String path,String token,Object body)throws Exception{return call("POST",path,token,body,UUID.randomUUID().toString());}
  Reply get(String path,String token)throws Exception{return call("GET",path,token,null,null);}
  JsonNode login(String account)throws Exception{
    var result=post("/api/auth/dev",null,Map.of("account",account));assertEquals(200,result.status());
    String token=result.data().get("token").asText();var joined=post("/api/me/class",token,Map.of("class_id",1,"name",account,"invite_code","123456"));assertEquals(200,joined.status());ObjectNode data=result.data().deepCopy();data.set("user",joined.data());return data;
  }
  Map<String,Object> book(int quantity){return Map.of("isbn",ISBN,"title","战斗机，起飞！","author","作者","publisher","出版社","quantity",quantity);}
  @Test void homepageAndMissingResources()throws Exception{
    var home=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/")).andReturn().getResponse();
    assertEquals(200,home.getStatus());
    assertEquals("index.html",home.getForwardedUrl());
    var page=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/index.html")).andReturn().getResponse();
    assertEquals(200,page.getStatus());
    assertTrue(page.getContentAsString(java.nio.charset.StandardCharsets.UTF_8).contains("书易记"));
    var missing=get("/missing-page.html",null);
    assertEquals(404,missing.status());
    assertEquals("页面或资源不存在",missing.data().get("error").asText());
    assertEquals(200,get("/api/health",null).status());
    assertEquals(401,get("/api/me",null).status());
  }
  @Test void isbnAndProductionGuards(){
    assertEquals("9780306406157",Rules.isbn("0-306-40615-2"));assertThrows(Rules.Problem.class,()->Rules.isbn("9787571427718"));
    assertThrows(Rules.Problem.class,()->new LibrarySettings(new MockEnvironment().withProperty("library.dev-auth","true")));
  }
  @Test void authenticationAndWechatBinding()throws Exception{
    assertEquals(401,get("/api/me",null).status());
    when(provider.openid("valid-code")).thenReturn("real-openid-test");
    var r=post("/api/auth/wechat",null,Map.of("code","valid-code","openid","forged","role","student"));
    assertEquals(200,r.status());assertEquals("student",r.data().at("/user/role").asText());assertFalse(r.data().has("openid"));
    assertEquals(0,db.count("SELECT COUNT(*) FROM users WHERE openid='real-openid-test'"));
    var again=post("/api/auth/wechat",null,Map.of("code","valid-code"));assertEquals(r.data().at("/user/id"),again.data().at("/user/id"));
    String token=r.data().get("token").asText();
    assertEquals("student",get("/api/me",token).data().get("role").asText());
    assertEquals(403,post("/api/classes",token,Map.of("name","微信教师新建班级")).status());
    post("/api/logout",token,Map.of());assertEquals(401,get("/api/me",token).status());

    var cloudRequest=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/wechat").contentType("application/json")
      .header("X-WX-OPENID","cloud-openid-test").header("X-WX-APPID","wxe2662392b1565dab").content("{}");
    var cloudResult=mvc.perform(cloudRequest).andReturn().getResponse();
    assertEquals(200,cloudResult.getStatus());
    assertEquals(0,db.count("SELECT COUNT(*) FROM users WHERE openid='cloud-openid-test'"));
    verify(provider,times(2)).openid("valid-code");
    var wrongApp=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/wechat").contentType("application/json")
      .header("X-WX-OPENID","forged-openid").header("X-WX-APPID","wrong-app").content("{}");
    assertEquals(401,mvc.perform(wrongApp).andReturn().getResponse().getStatus());
  }
  @Test void defaultStudentRoleAndOptionalTeacherMode(){
    assertEquals("student",new LibrarySettings(new MockEnvironment()).role("real-wechat-user"));
    var studentMode=new LibrarySettings(new MockEnvironment().withProperty("library.default-role","student").withProperty("library.admin-openids","listed-teacher"));
    assertEquals("student",studentMode.role("real-wechat-user"));
    assertEquals("teacher",studentMode.role("listed-teacher"));
    assertThrows(Rules.Problem.class,()->new LibrarySettings(new MockEnvironment().withProperty("library.default-role","invalid")));
  }
  @Test void platformTeacherCodeAndStudentInviteFlow()throws Exception{
    var student=post("/api/auth/dev",null,Map.of("account","student"));String token=student.data().get("token").asText();
    assertEquals(403,post("/api/classes",token,Map.of("name","不能创建")).status());
    String teacherCode="008921";
    db.update("INSERT INTO teacher_codes(id,code_hash,code_value,updated_at) VALUES(1,?,?,?)",Rules.hash(teacherCode),teacherCode,Rules.time());
    assertEquals(403,post("/api/me/teacher",token,Map.of("name","王老师","teacher_code",teacherCode.equals("000000")?"000001":"000000")).status());
    var applied=post("/api/me/teacher",token,Map.of("name","王老师","teacher_code",teacherCode));assertEquals(200,applied.status());assertEquals("teacher",applied.data().get("role").asText());assertEquals(0,db.count("SELECT COUNT(*) FROM users"));
    assertEquals(400,post("/api/me/class/create",token,Map.of("name","","user_name","王老师")).status());assertEquals(0,db.count("SELECT COUNT(*) FROM users"));
    var cls=post("/api/me/class/create",token,Map.of("name","新班级","user_name","王老师"));assertEquals(201,cls.status());assertTrue(cls.data().get("invite_code").asText().matches("\\d{6}"));assertEquals(1,db.count("SELECT COUNT(*) FROM users"));
    assertEquals(1,db.count("SELECT COUNT(*) FROM platform_roles WHERE role='teacher'"));
    var other=post("/api/auth/dev",null,Map.of("account","student2"));String studentToken=other.data().get("token").asText();
    assertEquals(403,post("/api/me/join",studentToken,Map.of("name","小明","invite_code","000000")).status());assertEquals(1,db.count("SELECT COUNT(*) FROM users"));
    var joined=post("/api/me/join",studentToken,Map.of("name","小明","invite_code",cls.data().get("invite_code").asText()));
    assertEquals(200,joined.status());assertEquals(cls.data().get("id").asLong(),joined.data().get("class_id").asLong());
  }
  @Test void teacherRejoiningClassRestoresSharedRole()throws Exception{
    var teacher=login("teacher");String token=teacher.get("token").asText();long id=teacher.at("/user/id").asLong();
    db.update("DELETE FROM platform_roles WHERE user_id=?",id);
    assertEquals(0,db.count("SELECT COUNT(*) FROM platform_roles WHERE user_id=?",id));
    assertEquals(200,post("/api/me/class",token,Map.of("class_id",1,"name","老师")).status());
    assertEquals(1,db.count("SELECT COUNT(*) FROM platform_roles WHERE user_id=? AND role='teacher'",id));
  }
  @Test void platformRoleAndOneTimeWechatBinding()throws Exception{
    String code="ABCD1234EF56";
    db.update("INSERT INTO users(id,openid,name,class_id,created_at) VALUES(90,'platform:teacher','李老师',1,?)",Rules.time());
    db.update("INSERT INTO platform_roles(user_id,role) VALUES(90,'teacher')");
    db.update("INSERT INTO platform_bindings(user_id,code_hash,expires_at) VALUES(90,?,?)",Rules.hash(code),Rules.time(java.time.Instant.now().plusSeconds(3600)));
    when(provider.openid("binding-code")).thenReturn("real-platform-openid");
    var login=post("/api/auth/wechat",null,Map.of("code","binding-code"));String token=login.data().get("token").asText();
    assertEquals(403,post("/api/me/claim",token,Map.of("binding_code","wrong")).status());
    var bound=post("/api/me/claim",token,Map.of("binding_code",code));
    assertEquals(200,bound.status());assertEquals(90,bound.data().get("id").asLong());assertEquals("李老师",bound.data().get("name").asText());
    assertEquals("teacher",get("/api/me",token).data().get("role").asText());
    assertEquals(0,db.count("SELECT COUNT(*) FROM platform_bindings WHERE user_id=90"));
    db.update("UPDATE platform_roles SET role='student' WHERE user_id=90");
    assertEquals("student",get("/api/me",token).data().get("role").asText());
    assertEquals(403,post("/api/classes",token,Map.of("name","不应创建的班级")).status());
  }
  @Test void classInviteIsSharedByTeachersInSameClass()throws Exception{
    String first=login("teacher").get("token").asText(),second=login("student2").get("token").asText(),student=login("student").get("token").asText();
    String teacherCode="002468";db.update("INSERT INTO teacher_codes(id,code_hash,code_value,updated_at) VALUES(1,?,?,?)",Rules.hash(teacherCode),teacherCode,Rules.time());
    assertEquals(200,post("/api/me/teacher",second,Map.of("name","第二位老师","teacher_code",teacherCode)).status());
    assertEquals(403,get("/api/classes/invite",student).status());
    assertEquals(403,post("/api/classes/invite",student,Map.of()).status());
    String original=get("/api/classes/invite",first).data().get("invite_code").asText();
    assertEquals("123456",original);assertEquals(original,get("/api/classes/invite",second).data().get("invite_code").asText());
    String changed=post("/api/classes/invite",first,Map.of()).data().get("invite_code").asText();
    assertEquals(changed,get("/api/classes/invite",second).data().get("invite_code").asText());
    String changedAgain=post("/api/classes/invite",second,Map.of()).data().get("invite_code").asText();
    assertNotEquals(changed,changedAgain);assertEquals(changedAgain,get("/api/classes/invite",first).data().get("invite_code").asText());
  }
  @Test void intakeBorrowPartialReturnAndIdempotency()throws Exception{
    var teacher=login("teacher");var student=login("student");String token=teacher.get("token").asText();
    var a=call("POST","/api/inventory",token,book(3),"intake_1234");assertEquals(201,a.status());assertEquals(3,a.data().get("available").asInt());
    assertEquals(3,call("POST","/api/inventory",token,book(3),"intake_1234").data().get("total").asInt());
    assertEquals(409,call("POST","/api/inventory",token,book(4),"intake_1234").status());
    var loan=post("/api/loans",token,Map.of("isbn",ISBN,"quantity",2,"user_id",student.at("/user/id").asLong()));assertEquals(201,loan.status());
    assertEquals(1,loan.data().at("/inventory/available").asInt());String path="/api/loans/"+loan.data().at("/loan/id").asLong()+"/return";
    var partial=call("POST",path,token,Map.of("quantity",1),"return_1234");assertEquals(200,partial.status());assertTrue(partial.data().at("/loan/returned_at").isNull());
    assertEquals(2,call("POST",path,token,Map.of("quantity",1),"return_1234").data().at("/inventory/available").asInt());
    assertEquals(409,post(path,token,Map.of("quantity",2)).status());
    assertEquals(3,post(path,token,Map.of("quantity",1)).data().at("/inventory/available").asInt());assertEquals(409,post(path,token,Map.of("quantity",1)).status());
    assertEquals(4,db.count("SELECT COUNT(*) FROM events"));
    assertEquals(1,get("/api/events?action=borrow",token).data().get("total").asInt());
    assertEquals(2,get("/api/events?page=1&limit=2",token).data().get("items").size());
    assertEquals(2,get("/api/events?page=2&limit=2",token).data().get("items").size());
    assertEquals(400,get("/api/events?action=invalid",token).status());
  }
  @Test void intakeUpdatesExistingBookOnlyWhenConfirmed()throws Exception{
    String token=login("teacher").get("token").asText();
    post("/api/inventory",token,Map.of("isbn",ISBN,"title","原书名","quantity",1));
    assertEquals("原书名",post("/api/inventory",token,Map.of("isbn",ISBN,"title","不应覆盖","quantity",1)).data().get("title").asText());
    var updated=post("/api/inventory",token,Map.of("isbn",ISBN,"title","新书名","author","新作者","publisher","新出版社","quantity",1,"update_book",true));
    assertEquals(201,updated.status());assertEquals("新书名",updated.data().get("title").asText());assertEquals(3,updated.data().get("total").asInt());
  }
  @Test void studentPermissionsAndClassIsolation()throws Exception{
    JsonNode teacher=login("teacher"),a=login("student"),b=login("student2");String t=teacher.get("token").asText(),s=a.get("token").asText(),other=b.get("token").asText();
    assertEquals(200,post("/api/me/class",s,Map.of("class_id",1,"name","新姓名")).status());
    assertEquals(403,post("/api/inventory",s,book(1)).status());assertEquals(403,get("/api/members",s).status());
    post("/api/inventory",t,book(2));var loan=post("/api/loans",t,Map.of("isbn",ISBN,"quantity",1,"user_id",a.at("/user/id").asLong()));
    String path="/api/loans/"+loan.data().at("/loan/id").asLong()+"/return";assertEquals(403,post(path,s,Map.of("quantity",1)).status());assertEquals(0,get("/api/loans",other).data().get("total").asInt());
    var cls=post("/api/classes",t,Map.of("name","第二班")).data();
    var join=Map.of("name","student","class_id",cls.get("id").asLong(),"invite_code",cls.get("invite_code").asText());
    assertEquals(409,post("/api/me/class",s,join).status());assertEquals(200,post("/api/me/class",other,join).status());
    assertEquals(404,get("/api/books/"+ISBN,other).status());post("/api/me/class",t,join);assertEquals(404,post(path,t,Map.of("quantity",1)).status());
  }
  @Test void concurrentBorrowCannotOversell()throws Exception{
    JsonNode teacher=login("teacher"),student=login("student");String token=teacher.get("token").asText();post("/api/inventory",token,book(1));
    ExecutorService pool=Executors.newFixedThreadPool(8);
    try{
      List<Callable<Integer>> actions=new ArrayList<>();for(int i=0;i<8;i++)actions.add(()->post("/api/loans",token,Map.of("isbn",ISBN,"quantity",1,"user_id",student.at("/user/id").asLong())).status());
      var results=pool.invokeAll(actions);int successes=0,conflicts=0;for(var f:results){int code=f.get();if(code==201)successes++;if(code==409)conflicts++;}
      assertEquals(1,successes);assertEquals(7,conflicts);assertEquals(0,get("/api/books/"+ISBN,token).data().get("available").asInt());
    }finally{pool.shutdownNow();}
  }
  @Test void validationLookupAndCacheResponseShape()throws Exception{
    String token=login("teacher").get("token").asText();
    assertEquals(400,post("/api/inventory",token,book(-1)).status());assertEquals(400,get("/api/books?page=0",token).status());
    assertEquals(0,get("/api/books?q=%25'OR1=1",token).data().get("total").asInt());
    when(provider.lookup(ISBN)).thenReturn(new LinkedHashMap<>(Map.of("isbn",ISBN,"found",false,"warning","未找到")));
    var missing=get("/api/books/lookup/"+ISBN,token);assertEquals(200,missing.status());assertFalse(missing.data().get("found").asBoolean());assertTrue(missing.data().get("inventory").isNull());
    post("/api/inventory",token,book(1));var local=get("/api/books/lookup/"+ISBN,token);assertTrue(local.data().get("found").asBoolean());assertEquals("local",local.data().get("from").asText());verify(provider,times(1)).lookup(ISBN);
  }
  @Test void coversAreStoredInDatabaseAndServedAsImages()throws Exception{
    byte[] image={-1,-40,-1,0};String filename=Rules.hash(image)+".jpg";
    db.update("INSERT INTO covers(filename,media_type,image_data,created_at) VALUES(?,?,?,?)",filename,"image/jpeg",image,Rules.time());
    var result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/covers/"+filename)).andReturn().getResponse();
    assertEquals(200,result.getStatus());assertEquals("image/jpeg",result.getContentType());assertArrayEquals(image,result.getContentAsByteArray());
    String token=login("teacher").get("token").asText();
    var encoded=get("/api/covers/"+filename,token);
    assertEquals(200,encoded.status());assertEquals("image/jpeg",encoded.data().get("mediaType").asText());
    assertArrayEquals(image,java.util.Base64.getDecoder().decode(encoded.data().get("base64").asText()));
  }
}
