import { apiRequest } from "./client";
export type MetricSeries={scopeType:string;scopeId:string;metric:string;resolutionSeconds:number;from:string;to:string;points:Array<{at:string;value:number;samples:number}>};
export const metricsApi={range:(scopeType:string,scopeId:string,metric:string)=>{const to=new Date(),from=new Date(to.getTime()-3600000);return apiRequest<MetricSeries>(`/api/administration/metrics?scopeType=${scopeType}&scopeId=${scopeId}&metric=${metric}&from=${from.toISOString()}&to=${to.toISOString()}&resolutionSeconds=60&maxPoints=120`);}};
