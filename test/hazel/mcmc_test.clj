(ns hazel.mcmc-test
  (:require [clojure.test :refer [deftest is]]
            [hazel.fixtures :as f]
            [hazel.inference.observation :as o]
            [hazel.inference.mcmc :as mcmc]
            [hazel.inference.particle :as particle]
            [hazel.inference.diagnostics :as diagnostics]
            [hazel.math.numeric :as n]
            [hazel.random-test :as sample]
            [hazel.simulation.random :as random]))

(deftest pseudo-marginal-rejection-retains-estimate
  (let [sensors (o/compile-sensors f/birth [{:species :x :kind :gaussian :sigma 1}])
        observations [{:time 2 :values {:x 5}}]
        run #(mcmc/sample f/birth [:birth] sensors observations
                          {:birth {:kind :gamma :shape 2 :rate 1}} 30 42
                          {:particles 40 :proposal-scales [2.0]})
        r (run)]
    (is (= :complete (:status r)))
    (is (= r (run)))
    (is (< 0 (:acceptance-rate r) 1))
    (doseq [[previous current] (partition 2 1 (:samples r)) :when (not (:accepted? current))]
      (is (= (dissoc previous :accepted?) (dissoc current :accepted?))))))

(deftest chain-diagnostics
  (let [a (sample/samples random/normal 1 500) b (sample/samples random/normal 2 500)
        rhat (diagnostics/split-rhat [a b])]
    (is (< (:value rhat) 1.05))
    (is (> (diagnostics/ess a) 250)))
  (is (> (:value (diagnostics/split-rhat [(vec (range 100)) (vec (range 100 200))])) 1.5)))

(deftest outside-prior-does-not-run-likelihood-regression
  (let [calls (atom 0)]
    (with-redefs [particle/filter (fn [& _]
                                   (swap! calls inc)
                                   {:status :complete :log-likelihood 0.0})]
      (let [r (mcmc/sample f/switch [:activate :deactivate] [] []
                           {:activate {:kind :uniform :lower 0.399 :upper 0.401}
                            :deactivate {:kind :uniform :lower 0.799 :upper 0.801}}
                           5 42 {:proposal-scales [10.0 10.0]})]
        (is (= :complete (:status r)))
        (is (= 1 @calls))
        (is (zero? (:accepted r)))))))


(defn- prior-ess [xs]
  (let [size (count xs)
        pairs (map (fn [k] (+ (diagnostics/autocorrelation xs k)
                             (diagnostics/autocorrelation xs (inc k))))
                   (range 0 (dec size) 2))
        monotone (rest (reductions min ##Inf (take-while pos? pairs)))
        tau (max 1.0 (- (* 2.0 (n/sum monotone)) 1.0))]
    (max 1.0 (min (double size) (/ size tau)))))

(deftest shared-ess-centering-preserves-diagnostic
  (doseq [size [4 5 7 16 31 64 127 256]
          kind (range 4)]
    (let [xs (case kind
               0 (vec (range size))
               1 (mapv #(Math/sin (/ (double %) 12.0)) (range size))
               2 (vec (repeat size 2.5))
               3 (sample/samples random/normal (inc size) size))]
      (is (= (Double/doubleToLongBits (prior-ess xs))
             (Double/doubleToLongBits (diagnostics/ess xs)))))))

(deftest shared-ess-centering-reduces-native-work
  (let [xs (mapv double (range 256))
        calls (atom 0)
        original diagnostics/mean
        measured (fn [f]
                   (reset! calls 0)
                   (let [start (System/nanoTime)
                         value (with-redefs [diagnostics/mean (fn [v] (swap! calls inc) (original v))]
                                 (f xs))]
                     {:value value :calls @calls :ms (/ (- (System/nanoTime) start) 1e6)}))
        runs (mapv (fn [i]
                     (if (even? i)
                       [(measured prior-ess) (measured diagnostics/ess)]
                       (let [fast (measured diagnostics/ess) old (measured prior-ess)] [old fast])))
                   (range 3))]
    (doseq [[old fast] runs]
      (is (= (:value old) (:value fast)))
      (is (> (:calls old) 1))
      (is (= 1 (:calls fast))))
    (println "ESS native paired trend:"
             (:calls (ffirst runs)) "->" (:calls (second (first runs))) "mean evaluations;"
             (nth (sort (map (comp :ms first) runs)) 1) "->"
             (nth (sort (map (comp :ms second) runs)) 1) "ms")))
