package com.pulsegrid.controlplane.admission.policy;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.ClusterCapacity;
import com.pulsegrid.controlplane.admission.ClusterCapacityCatalog;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;



public class RegionAdmissionPolicy implements JobAdmissionPolicy{

    private final List<ClusterCapacity> clusterCapacities; 
    
    public RegionAdmissionPolicy(final ClusterCapacityCatalog clusterCapacityCatalog){

        // might be better to call findAll in spring config then inject List<ClusterCapacity> instead ... ? 
        // doing evaluate on each search could become costly to the database, although we do not have many clusters? 
        this.clusterCapacities = clusterCapacityCatalog.findAll();
    }

    public List<AdmissionViolation> evaluate(JobSubmissionRequest request) {

        List<AdmissionViolation> violations = new ArrayList<>(); 

        final String preferredRegion = request.preferredRegion(); 
        
        // might be a validator class in existing library for edge case checks like this? 
        if (request.regionMode() == RegionMode.REQUIRE && (preferredRegion != null && preferredRegion.length() == 0) || (preferredRegion == null)){
            violations.add(new AdmissionViolation("preferredRegion","PREFERRED_REGION_REQUIRED", "Preferred region must be supplied if region is REQUIRED"));
        }


        if (preferredRegion != null){ 

            boolean matched_cluster_region = false; 
            for (ClusterCapacity clusterCapacity : this.clusterCapacities){ 
                if (StringUtils.equals(preferredRegion, clusterCapacity.region())){
                    matched_cluster_region = true; 
                    break;
                }
            }

            if (!matched_cluster_region){
                violations.add(new AdmissionViolation("preferredRegion","UNKNOWN_REGION","Unknown cluster region"));
            }
        }



        return violations; 
    }
}
