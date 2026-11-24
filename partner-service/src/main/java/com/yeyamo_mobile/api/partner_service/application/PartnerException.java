package com.yeyamo_mobile.api.partner_service.application;
import java.util.Map;
import org.springframework.http.HttpStatus;
public class PartnerException extends RuntimeException{
 private final String code;private final HttpStatus status;private final Map<String,Object> details;
 public PartnerException(String c,String m,HttpStatus s){this(c,m,s,null);}
 public PartnerException(String c,String m,HttpStatus s,Map<String,Object> d){super(m);code=c;status=s;details=d;}
 public String getCode(){return code;}public HttpStatus getStatus(){return status;}public Map<String,Object> getDetails(){return details;}
}
