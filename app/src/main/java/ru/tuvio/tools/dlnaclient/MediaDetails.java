package ru.tuvio.tools.dlnaclient;
import java.util.*;
final class MediaDetails {
 static long duration(String value) {
  try { String[] p=value.split(":"); if(p.length!=3)return 0;
   return Math.max(0,Math.round((Long.parseLong(p[0])*3600+Long.parseLong(p[1])*60+Double.parseDouble(p[2]))*1000));
  }catch(Exception e){return 0;}
 }
 static long date(String value) {
  if(value==null || value.isEmpty())return 0;
  try{return java.time.Instant.parse(value).toEpochMilli();}catch(Exception ignored){}
  try{return java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli();}catch(Exception ignored){}
  try{return java.time.LocalDate.parse(value.substring(0,10)).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli();}catch(Exception ignored){return 0;}
 }
 static String subtitleMime(String type,String url) {
  String mime=(type==null?"":type).toLowerCase(Locale.ROOT).split(";",2)[0].trim();
  String path=(url==null?"":url).split("[?#]",2)[0].toLowerCase(Locale.ROOT);
  if(mime.equals("srt")||mime.contains("subrip")||mime.equals("text/srt")||path.endsWith(".srt"))return "application/x-subrip";
  if(mime.equals("vtt")||mime.equals("text/vtt")||path.endsWith(".vtt"))return "text/vtt";
  if(mime.equals("ssa")||mime.equals("ass")||mime.equals("text/x-ssa")||mime.equals("text/x-ass")||path.endsWith(".ass")||path.endsWith(".ssa"))return "text/x-ssa";
  if(mime.equals("ttml")||mime.equals("application/ttml+xml")||path.endsWith(".ttml")||path.endsWith(".dfxp"))return "application/ttml+xml";
  return null;
 }
 static String stem(String title) {
  return title.toLowerCase(Locale.ROOT).replaceFirst("\\.(mkv|mp4|avi|mov|m2ts|ts|webm|m4v|mpg|mpeg|srt|vtt|ass|ssa|ttml)$", "");
 }
 static void addSubtitle(DmsItem video,DmsItem.Subtitle sub) {
  for(DmsItem.Subtitle old:video.subtitles)if(old.url.equals(sub.url))return;
  video.subtitles.add(sub);
 }
 static void attachSidecars(List<DmsItem> items) {
  attachSidecars(items, null);
 }
 static void attachSidecars(List<DmsItem> items, String baseUrl) {
  // Index once per folder. A subtitle named Film.ru.srt may belong to both
  // Film.ru.mkv (exact match) and Film.mkv (Russian track).
  Map<String,List<DmsItem.Subtitle>> byTitle=new HashMap<>();
  PosterSource posters = new PosterSource(baseUrl);
  List<DmsItem> media=new ArrayList<>();
  for(DmsItem item:items) {
   if(item.isFolder || item.url==null)continue;
   if(item.isVideo()) { media.add(item); continue; }
   if(PosterSource.image(item.mimeType, item.url) || PosterSource.image(item.mimeType, item.title)) {
    posters.add(item);
    continue;
   }
   String mime=subtitleMime(item.mimeType,item.url);
   if(mime==null)continue;
   String name=stem(item.title);
   byTitle.computeIfAbsent(name,k->new ArrayList<>())
           .add(new DmsItem.Subtitle(item.url,mime,null,item.title));
   int dot=name.lastIndexOf('.');
   if(dot<0)continue;
   String language=name.substring(dot+1);
   if(language.matches("[a-z]{2,3}(-[a-z]{2})?")) {
    byTitle.computeIfAbsent(name.substring(0,dot),k->new ArrayList<>())
            .add(new DmsItem.Subtitle(item.url,mime,language,item.title));
   }
  }
  for(DmsItem video:media) {
   posters.attach(video, media.size()==1);
   if(byTitle.isEmpty())continue;
   List<DmsItem.Subtitle> matching=byTitle.get(stem(video.title));
   if(matching!=null)for(DmsItem.Subtitle sub:matching)addSubtitle(video,sub);
  }
 }
}
