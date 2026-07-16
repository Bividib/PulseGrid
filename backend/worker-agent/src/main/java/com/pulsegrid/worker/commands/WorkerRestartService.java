package com.pulsegrid.worker.commands;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Service;
@Service public class WorkerRestartService {public static final int RESTART_EXIT_CODE=42;private final ConfigurableApplicationContext context;public WorkerRestartService(ConfigurableApplicationContext context){this.context=context;}public void restartAfterAcknowledgement(){Thread thread=new Thread(()->{try{Thread.sleep(750);}catch(InterruptedException exception){Thread.currentThread().interrupt();return;}org.springframework.boot.SpringApplication.exit(context,()->RESTART_EXIT_CODE);System.exit(RESTART_EXIT_CODE);},"pulsegrid-worker-restart");thread.setDaemon(false);thread.start();}}
