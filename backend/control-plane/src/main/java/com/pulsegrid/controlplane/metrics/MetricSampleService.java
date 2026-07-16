package com.pulsegrid.controlplane.metrics;
import com.pulsegrid.controlplane.cluster.ClusterReader;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service public class MetricSampleService {
 private static final Set<String> TYPES=Set.of("cluster","worker"),METRICS=Set.of("cpu_used","memory_used_mb","queue_depth","running_attempts");
 private final NamedParameterJdbcTemplate jdbc;private final ClusterReader clusters;private final WorkerRegistry workers;private final Clock clock;
 public MetricSampleService(NamedParameterJdbcTemplate jdbc,ClusterReader clusters,WorkerRegistry workers,Clock clock){this.jdbc=jdbc;this.clusters=clusters;this.workers=workers;this.clock=clock;}
 @Scheduled(fixedDelayString="${pulsegrid.metrics.sample-ms:5000}") @Transactional public void sample(){Instant now=clock.instant();clusters.list().forEach(c->{insert("cluster",c.clusterId(),"cpu_used",Math.max(0,(c.totalCpu()==null?0:c.totalCpu())-(c.availableCpu()==null?0:c.availableCpu())),now);insert("cluster",c.clusterId(),"memory_used_mb",Math.max(0,(c.totalMemoryMb()==null?0:c.totalMemoryMb())-(c.availableMemoryMb()==null?0:c.availableMemoryMb())),now);insert("cluster",c.clusterId(),"queue_depth",c.queueDepth(),now);insert("cluster",c.clusterId(),"running_attempts",c.runningAttemptCount(),now);});workers.list().forEach(w->{insert("worker",w.workerId(),"cpu_used",Math.max(0,w.totalCpu()-w.availableCpu()),now);insert("worker",w.workerId(),"memory_used_mb",Math.max(0,w.totalMemoryMb()-w.availableMemoryMb()),now);});}
 @Scheduled(cron="0 15 * * * *") @Transactional public void retain(){jdbc.update("DELETE FROM metric_samples WHERE sampled_at<:cutoff",new MapSqlParameterSource("cutoff",Timestamp.from(clock.instant().minus(Duration.ofHours(24)))));}
 public Series range(String type,UUID id,String metric,Instant from,Instant to,int resolutionSeconds,int maxPoints){if(!TYPES.contains(type)||!METRICS.contains(metric))throw new IllegalArgumentException("Unsupported metric scope or name.");if(from==null||to==null||!from.isBefore(to)||Duration.between(from,to).compareTo(Duration.ofHours(24))>0)throw new IllegalArgumentException("Metric range must be positive and at most 24 hours.");int resolution=Math.min(Math.max(resolutionSeconds,5),3600),limit=Math.min(Math.max(maxPoints,1),500);var parameters=new MapSqlParameterSource().addValue("type",type).addValue("id",id).addValue("metric",metric).addValue("from",Timestamp.from(from)).addValue("to",Timestamp.from(to)).addValue("seconds",resolution).addValue("limit",limit);List<Point> points=jdbc.query("""
   SELECT to_timestamp(floor(extract(epoch FROM sampled_at)/:seconds)*:seconds) bucket,avg(value) value,count(*) samples
   FROM metric_samples WHERE scope_type=:type AND scope_id=:id AND metric=:metric AND sampled_at>=:from AND sampled_at<=:to
   GROUP BY bucket ORDER BY bucket LIMIT :limit
   """,parameters,(rs,row)->new Point(rs.getTimestamp(1).toInstant(),rs.getDouble(2),rs.getInt(3)));return new Series(type,id,metric,resolution,from,to,points);}
 private void insert(String type,UUID id,String metric,double value,Instant at){jdbc.update("INSERT INTO metric_samples(scope_type,scope_id,metric,value,sampled_at) VALUES (:type,:id,:metric,:value,:at) ON CONFLICT DO NOTHING",new MapSqlParameterSource().addValue("type",type).addValue("id",id).addValue("metric",metric).addValue("value",value).addValue("at",Timestamp.from(at)));}
 public record Point(Instant at,double value,int samples){} public record Series(String scopeType,UUID scopeId,String metric,int resolutionSeconds,Instant from,Instant to,List<Point> points){}
}
