package gov.lgu.hrmis.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.transaction.event.TransactionalEventListener;

/** Single-node, bounded fixed windows. Never trusts client-supplied forwarding headers. */
public final class LoginAttemptThrottle {
    private record Key(String source,String identity) {}
    private static final class Window { final Instant until; int attempts; Window(Instant until){this.until=until;} }
    private final Map<Key,Window> windows=new LinkedHashMap<>();
    private final Clock clock;
    private final int pairLimit,sourceLimit,capacity;
    private final Duration duration;
    public LoginAttemptThrottle(){this(Clock.systemUTC(),10,120,10000,Duration.ofMinutes(1));}
    public LoginAttemptThrottle(Clock clock,int pairLimit,int sourceLimit,int capacity,Duration duration){
        if(pairLimit<1||sourceLimit<pairLimit||capacity<2||duration.isNegative()||duration.isZero())throw new IllegalArgumentException("Invalid throttle limits");
        this.clock=clock;this.pairLimit=pairLimit;this.sourceLimit=sourceLimit;this.capacity=capacity;this.duration=duration;
    }
    public synchronized boolean allow(String username,String source){
        Instant now=clock.instant();windows.values().removeIf(w->!w.until.isAfter(now));
        Key origin=new Key(source,""),pair=new Key(source,identity(username));
        // Existing windows are never evicted by attackers flooding new identities.
        int needed=(windows.containsKey(origin)?0:1)+(windows.containsKey(pair)?0:1);
        if(windows.size()+needed>capacity)return false;
        Window overall=windows.computeIfAbsent(origin,k->new Window(now.plus(duration)));
        Window account=windows.computeIfAbsent(pair,k->new Window(now.plus(duration)));
        if(overall.attempts>=sourceLimit||account.attempts>=pairLimit)return false;
        overall.attempts++;account.attempts++;return true;
    }
    public synchronized void succeeded(String username,String source){windows.remove(new Key(source,identity(username)));}
    public record CredentialsChanged(String username) {}
    @TransactionalEventListener
    public synchronized void credentialsChanged(CredentialsChanged event){
        String identity=identity(event.username());windows.keySet().removeIf(k->k.identity.equals(identity));
    }
    private String identity(String username){
        String value=username==null?"":username.trim();
        // Oversized input never allocates unbounded retained keys.
        if(value.length()>100)value="<invalid-length>";
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
