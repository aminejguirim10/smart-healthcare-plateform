const grpc = require("@grpc/grpc-js");
const protoLoader = require("@grpc/proto-loader");
const path = require("path");

const TARGET = process.env.GRPC_TARGET || "localhost:9090";
const PROTO = process.env.PROTO_PATH || path.join(__dirname, "telemetrie.proto");
const SIMULATE_FALL = process.env.SIMULATE_FALL === "true";
const SIMULATE_CRITICAL_ALERTS = process.env.SIMULATE_CRITICAL_ALERTS === "true";

const packageDef = protoLoader.loadSync(PROTO, {
  keepCase: false,
  longs: Number,
  enums: String,
  defaults: true,
  oneofs: true,
});
const proto = grpc.loadPackageDefinition(packageDef).telemetrie;
const client = new proto.TelemetrieService(TARGET, grpc.credentials.createInsecure());

const patients = [
  { ins: "90000001", device: "HOLTER-TN-01", baseHr: 78, spike: SIMULATE_CRITICAL_ALERTS },
  { ins: "90000002", device: "SPO2-TN-02", baseHr: 84, spike: false, supplementalOxygen: true },
  { ins: "90000003", device: "CGM-TN-03", baseHr: 72, spike: false },
];
let simulatedFallSent = false;
let simulatedFallPending = false;
let activeCall;

function jitter(n, amp) {
  return Math.round(n + (Math.random() * 2 - 1) * amp);
}

function sample(p, forceCritical) {
  const critical = forceCritical || (p.spike && Math.random() < 0.08);
  return {
    ins: p.ins,
    deviceId: p.device,
    timestampMs: Date.now(),
    heartRate: critical ? 142 + jitter(0, 8) : jitter(p.baseHr, 6),
    spo2: critical ? 84 + jitter(0, 2) : jitter(97, 1),
    systolic: critical ? 186 : jitter(128, 8),
    diastolic: critical ? 112 : jitter(78, 5),
    temperature: 36.4 + Math.random(),
    respiratoryRate: critical ? 31 : jitter(16, 2),
    fallDetected: SIMULATE_FALL && !simulatedFallSent && !simulatedFallPending &&
      p.ins === patients[0].ins,
    supplementalOxygen: p.supplementalOxygen || false,
    alteredMentalStatus: false,
  };
}

function openStream() {
  client.waitForReady(Date.now() + 10000, (readyError) => {
    if (readyError) {
      console.error("gRPC unavailable", readyError.message);
      setTimeout(openStream, 4000);
      return;
    }

    const call = client.StreamVitals((err, ack) => {
      if (err) {
        reconnect(err);
        return;
      }
      console.log("ack", ack);
    });
    activeCall = call;
    let reconnecting = false;

    function reconnect(error) {
      if (reconnecting) return;
      reconnecting = true;
      clearInterval(interval);
      if (activeCall === call) {
        activeCall = undefined;
        simulatedFallPending = false;
      }
      console.error("stream error", error.message);
      setTimeout(openStream, 4000);
    }

    call.on("error", reconnect);
    call.on("close", () => reconnect(new Error("stream closed")));
    console.log("IoT -> gRPC", TARGET);
    const interval = setInterval(() => {
      for (const p of patients) {
        const vitals = sample(p, false);
        if (vitals.fallDetected) simulatedFallPending = true;
        call.write(vitals, (writeError) => {
          if (!vitals.fallDetected || activeCall !== call) return;
          simulatedFallPending = false;
          if (writeError) {
            console.error("fall write failed", writeError.message);
          } else {
            simulatedFallSent = true;
          }
        });
        process.stdout.write(
          `${vitals.ins.slice(-4)} FC=${vitals.heartRate} SpO2=${vitals.spo2}\n`
        );
      }
    }, 2500);
  });
}

openStream();
