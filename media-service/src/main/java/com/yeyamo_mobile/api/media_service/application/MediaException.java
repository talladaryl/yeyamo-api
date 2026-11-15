package com.yeyamo_mobile.api.media_service.application;
import java.util.Map;
public class MediaException extends RuntimeException{
 private final String code;
 /** Extra, non-sensitive fields merged into the error body by the REST advice. */
 private final Map<String,Object> details;
 public MediaException(String c,String m){this(c,m,Map.of());}
 public MediaException(String c,String m,Throwable cause){super(m,cause);code=c;details=Map.of();}
 public MediaException(String c,String m,Map<String,Object> details){
  super(m);code=c;this.details=details==null?Map.of():Map.copyOf(details);}
 public String getCode(){return code;}
 public Map<String,Object> getDetails(){return details;}
}
