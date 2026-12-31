import okhttp3.*;
import java.util.concurrent.TimeUnit;
/** 푸시 서버가 연결을 닫을 때 앱이 언제 알아채는지. args[0] = now(지금 앱과 같음) | fix(onClosing 추가), 확인 간격 6초 = 실제 4분 */
public class T {
  public static void main(String[] a) throws Exception {
    boolean fix = a[0].equals("fix");
    OkHttpClient c = new OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(6, TimeUnit.SECONDS).build();
    long t0 = System.nanoTime();
    java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
    c.newWebSocket(new Request.Builder().url("http://127.0.0.1:" + a[1] + "/").build(), new WebSocketListener() {
      void p(String s) { System.out.printf("RESULT %s %s %.1fs %s%n", a[0], a[2], (System.nanoTime() - t0) / 1e9, s); }
      public void onOpen(WebSocket s, Response r) { p("연결됨"); }
      public void onMessage(WebSocket s, String t) { p("서버: " + t); }
      public void onClosing(WebSocket s, int code, String why) { if (fix) { s.close(1000, null); p("알아챔(onClosing " + code + ")"); done.countDown(); } }
      public void onClosed(WebSocket s, int code, String why) { p("알아챔(onClosed)"); done.countDown(); }
      public void onFailure(WebSocket s, Throwable t, Response r) { p("알아챔(onFailure " + t + ")"); done.countDown(); }
    });
    if (!done.await(40, TimeUnit.SECONDS)) System.out.println("RESULT " + a[0] + " " + a[2] + " 40초 동안 모름");
    System.exit(0);
  }
}
