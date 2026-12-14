package com.pulsegrid.controlplane.notifications;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class NotificationService {
    private final NamedParameterJdbcTemplate jdbc; private final Clock clock;
    public NotificationService(NamedParameterJdbcTemplate jdbc, Clock clock) { this.jdbc=jdbc; this.clock=clock; }

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void projectJobEvents() {
        jdbc.update("""
                INSERT INTO notifications(id,user_id,source_event_id,job_id,category,title,message,created_at)
                SELECT gen_random_uuid(),s.user_id,e.id,e.job_id,
                  CASE e.event_type WHEN 'attempt.completed' THEN 'SUCCEEDED' WHEN 'job.retrying' THEN 'RETRYING'
                    WHEN 'attempt.cancelled' THEN 'CANCELLED' ELSE 'FAILED' END,
                  left(s.name, 90) || CASE e.event_type WHEN 'attempt.completed' THEN ' succeeded'
                    WHEN 'job.retrying' THEN ' is retrying' WHEN 'attempt.cancelled' THEN ' was cancelled' ELSE ' reached a terminal failure' END,
                  CASE e.event_type WHEN 'attempt.completed' THEN 'The workload completed successfully.'
                    WHEN 'job.retrying' THEN 'The workload entered bounded retry backoff.'
                    WHEN 'attempt.cancelled' THEN 'The workload was cancelled.' ELSE 'The workload exhausted retries or timed out.' END,
                  e.created_at
                FROM job_events e JOIN jobs j ON j.id=e.job_id JOIN job_submissions s ON s.id=j.submission_id
                LEFT JOIN notification_preferences p ON p.user_id=s.user_id
                WHERE e.event_type IN ('attempt.completed','job.retrying','attempt.cancelled','job.dead_lettered')
                  AND CASE e.event_type WHEN 'attempt.completed' THEN coalesce(p.succeeded,true)
                    WHEN 'job.retrying' THEN coalesce(p.retrying,true) WHEN 'attempt.cancelled' THEN coalesce(p.cancelled,true)
                    ELSE coalesce(p.failed,true) END
                ON CONFLICT (user_id,source_event_id,category) DO NOTHING
                """, new MapSqlParameterSource());

        jdbc.update("""
                INSERT INTO notifications(id,user_id,source_event_id,job_id,category,title,message,created_at)
                SELECT gen_random_uuid(),operation.requester_id,operation.id,NULL,'ADMINISTRATION',
                  CASE operation.operation_type
                    WHEN 'CLUSTER_DRAIN' THEN 'Cluster drain ' || lower(operation.state)
                    WHEN 'CLUSTER_RESUME' THEN 'Cluster resume ' || lower(operation.state)
                    WHEN 'WORKER_RESTART' THEN 'Worker restart ' || lower(operation.state)
                    ELSE 'Administrative operation ' || lower(operation.state) END,
                  coalesce(operation.safe_result,'The administrative operation finished.'),
                  coalesce(operation.finished_at,operation.updated_at)
                FROM administrative_operations operation
                LEFT JOIN notification_preferences preference ON preference.user_id=operation.requester_id
                WHERE operation.state IN ('SUCCEEDED','FAILED')
                  AND coalesce(preference.administrative_operations,true)
                ON CONFLICT (user_id,source_event_id,category) DO NOTHING
                """, new MapSqlParameterSource());
    }

    public NotificationPage list(UUID userId, boolean unreadOnly, int page, int size) {
        int safePage=Math.max(0,page), safeSize=Math.min(Math.max(1,size),50); String unread=unreadOnly?" AND read_at IS NULL":"";
        MapSqlParameterSource parameters=new MapSqlParameterSource().addValue("userId",userId).addValue("limit",safeSize).addValue("offset",safePage*safeSize);
        Long total=jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id=:userId AND deleted_at IS NULL"+unread,parameters,Long.class);
        Long unreadCount=jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id=:userId AND deleted_at IS NULL AND read_at IS NULL",parameters,Long.class);
        List<NotificationItem> items=jdbc.query("""
                SELECT id,job_id,category,title,message,read_at,created_at FROM notifications
                WHERE user_id=:userId AND deleted_at IS NULL
                """+unread+" ORDER BY created_at DESC,id DESC LIMIT :limit OFFSET :offset",parameters,(rs,row)->new NotificationItem(
                rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),rs.getString(4),rs.getString(5),instant(rs.getTimestamp(6)),instant(rs.getTimestamp(7))));
        long count=total==null?0:total; return new NotificationPage(items,safePage,safeSize,count,(int)Math.ceil((double)count/safeSize),unreadCount==null?0:unreadCount);
    }

    @Transactional public void markRead(UUID userId, UUID id) { int changed=jdbc.update("UPDATE notifications SET read_at=coalesce(read_at,:now) WHERE id=:id AND user_id=:userId AND deleted_at IS NULL",new MapSqlParameterSource().addValue("now",Timestamp.from(clock.instant())).addValue("id",id).addValue("userId",userId)); if(changed==0)throw new NoSuchElementException("Notification was not found."); }
    @Transactional public int markAllRead(UUID userId) { return jdbc.update("UPDATE notifications SET read_at=:now WHERE user_id=:userId AND deleted_at IS NULL AND read_at IS NULL",new MapSqlParameterSource().addValue("now",Timestamp.from(clock.instant())).addValue("userId",userId)); }
    @Transactional public void delete(UUID userId, UUID id) { int changed=jdbc.update("UPDATE notifications SET deleted_at=:now WHERE id=:id AND user_id=:userId AND deleted_at IS NULL",new MapSqlParameterSource().addValue("now",Timestamp.from(clock.instant())).addValue("id",id).addValue("userId",userId)); if(changed==0)throw new NoSuchElementException("Notification was not found."); }
    @Transactional public int deleteAll(UUID userId) { return jdbc.update("UPDATE notifications SET deleted_at=:now WHERE user_id=:userId AND deleted_at IS NULL",new MapSqlParameterSource().addValue("now",Timestamp.from(clock.instant())).addValue("userId",userId)); }
    public Preferences preferences(UUID userId) { return jdbc.query("SELECT succeeded,failed,retrying,cancelled,administrative_operations FROM notification_preferences WHERE user_id=:id",new MapSqlParameterSource("id",userId),(rs,row)->new Preferences(rs.getBoolean(1),rs.getBoolean(2),rs.getBoolean(3),rs.getBoolean(4),rs.getBoolean(5))).stream().findFirst().orElse(new Preferences(true,true,true,true,true)); }
    @Transactional public Preferences preferences(UUID userId, Preferences value) { jdbc.update("""
            INSERT INTO notification_preferences(user_id,succeeded,failed,retrying,cancelled,administrative_operations)
            VALUES (:id,:succeeded,:failed,:retrying,:cancelled,:operations)
            ON CONFLICT(user_id) DO UPDATE SET succeeded=excluded.succeeded,failed=excluded.failed,retrying=excluded.retrying,cancelled=excluded.cancelled,administrative_operations=excluded.administrative_operations,updated_at=now()
            """,new MapSqlParameterSource().addValue("id",userId).addValue("succeeded",value.succeeded()).addValue("failed",value.failed()).addValue("retrying",value.retrying()).addValue("cancelled",value.cancelled()).addValue("operations",value.administrativeOperations())); return preferences(userId); }
    private Instant instant(Timestamp value){return value==null?null:value.toInstant();}
    public record NotificationItem(UUID id,UUID jobId,String category,String title,String message,Instant readAt,Instant createdAt){}
    public record NotificationPage(List<NotificationItem> items,int page,int size,long totalItems,int totalPages,long unreadCount){}
    public record Preferences(boolean succeeded,boolean failed,boolean retrying,boolean cancelled,boolean administrativeOperations){}
}
