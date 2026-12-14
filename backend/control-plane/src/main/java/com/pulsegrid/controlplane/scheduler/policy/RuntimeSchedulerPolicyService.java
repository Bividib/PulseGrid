package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.controlplane.cluster.placement.*;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

public class RuntimeSchedulerPolicyService implements GlobalJobSelectionPolicy,GlobalClusterSelectionPolicy,LocalPlacementPolicy {
 public static final Set<String> JOB_POLICIES=Set.of("fifo","priority-aging","shortest-job-first","least-slack"),CLUSTER_POLICIES=Set.of("best-fit","spread"),LOCAL_POLICIES=Set.of("least-loaded","best-fit","spread");
 private final NamedParameterJdbcTemplate jdbc;private final Clock clock;
 public RuntimeSchedulerPolicyService(NamedParameterJdbcTemplate jdbc,Clock clock){this.jdbc=jdbc;this.clock=clock;}
 public Config get(){return jdbc.query("SELECT revision,job_policy,cluster_policy,local_policy,updated_at FROM scheduler_policy_config WHERE singleton",new MapSqlParameterSource(),(rs,row)->new Config(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getTimestamp(5).toInstant())).getFirst();}
 @Transactional public Config update(UUID requester,long revision,String job,String cluster,String local){validate(job,cluster,local);Instant now=clock.instant();int changed=jdbc.update("UPDATE scheduler_policy_config SET revision=revision+1,job_policy=:job,cluster_policy=:cluster,local_policy=:local,updated_by=:userId,updated_at=:now WHERE singleton AND revision=:revision",new MapSqlParameterSource().addValue("job",job).addValue("cluster",cluster).addValue("local",local).addValue("userId",requester).addValue("now",Timestamp.from(now)).addValue("revision",revision));if(changed==0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Scheduler policy revision changed; refresh before saving.");Config result=get();jdbc.update("INSERT INTO administrative_operations(id,operation_type,target_type,target_id,requester_id,state,requested_at,started_at,finished_at,safe_result) VALUES (:id,'SCHEDULER_POLICY_UPDATE','scheduler',:target,:userId,'SUCCEEDED',:now,:now,:now,:result)",new MapSqlParameterSource().addValue("id",UUID.randomUUID()).addValue("target",new UUID(0,1)).addValue("userId",requester).addValue("now",Timestamp.from(now)).addValue("result","Scheduler policies updated at revision "+result.revision()+"."));return result;}
 public void validate(String job,String cluster,String local){if(!JOB_POLICIES.contains(job)||!CLUSTER_POLICIES.contains(cluster)||!LOCAL_POLICIES.contains(local))throw new IllegalArgumentException("Unknown scheduler policy selection.");}
 @Override public Optional<JobCandidate> chooseJob(List<JobCandidate> values){GlobalJobSelectionPolicy delegate=switch(get().jobPolicy()){case"fifo"->new FifoJobSelectionPolicy();case"priority-aging"->new PriorityAgingJobSelectionPolicy(clock,300);case"shortest-job-first"->new ShortestJobFirstPolicy();case"least-slack"->new LeastSlackJobSelectionPolicy();default->throw new IllegalStateException("Invalid persisted job policy.");};return delegate.chooseJob(values);}
 @Override public Optional<ClusterChoice> chooseCluster(JobCandidate job,List<ClusterCandidate> values){GlobalClusterSelectionPolicy delegate=switch(get().clusterPolicy()){case"best-fit"->new BestFitClusterPolicy();case"spread"->new SpreadClusterPolicy();default->throw new IllegalStateException("Invalid persisted cluster policy.");};return delegate.chooseCluster(job,values);}
 @Override public Optional<WorkerChoice> chooseWorker(WorkerPlacementRequest request,List<WorkerSnapshot> values){LocalPlacementPolicy delegate=switch(get().localPolicy()){case"least-loaded"->new LeastLoadedWorkerPolicy();case"best-fit"->new BestFitWorkerPolicy();case"spread"->new SpreadWorkerPolicy();default->throw new IllegalStateException("Invalid persisted local policy.");};return delegate.chooseWorker(request,values);}
 public record Config(long revision,String jobPolicy,String clusterPolicy,String localPolicy,Instant updatedAt){}
}
