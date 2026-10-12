package com.tencent.wxcloudrun.library;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.Statement;
import java.util.*;
import java.util.function.Supplier;

@Component
public class LibraryStore {
  public final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final ObjectMapper json;
  public LibraryStore(JdbcTemplate jdbc,TransactionTemplate tx,ObjectMapper json){this.jdbc=jdbc;this.tx=tx;this.json=json;}
  public Map<String,Object> one(String sql,Object...args){var rows=jdbc.queryForList(sql,args);return rows.isEmpty()?null:rows.get(0);}
  public List<Map<String,Object>> all(String sql,Object...args){return jdbc.queryForList(sql,args);}
  public long count(String sql,Object...args){return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,args));}
  public int update(String sql,Object...args){return jdbc.update(sql,args);}
  public long insert(String sql,Object...args){
    var keys=new GeneratedKeyHolder();
    jdbc.update(c->{var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);return p;},keys);
    return Objects.requireNonNull(keys.getKey()).longValue();
  }
  // 数据库行锁跨实例有效；小规模班级写操作短事务串行，外部 HTTP 查询不在此锁内执行。
  public <T>T write(Supplier<T> action){return tx.execute(status->{jdbc.queryForObject("SELECT id FROM mutation_lock WHERE id=1 FOR UPDATE",Long.class);return action.get();});}
  public String json(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalArgumentException("JSON 格式错误");}}
  public Map<String,Object> object(String value){try{return json.readValue(value,new TypeReference<>(){});}catch(Exception e){throw new IllegalArgumentException("JSON 格式错误");}}
}
